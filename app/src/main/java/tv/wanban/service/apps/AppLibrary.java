package tv.wanban.service.apps;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.AtomicText;
import tv.wanban.service.market.IndexRequests;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.service.market.ContentTasks;
import tv.wanban.service.market.MarketRefresh;

/**
 * C-01 §五 / E-07 §4: the mini-app market source.
 *
 * <p>Remote channel index ({@code index.json}) first, cached copy as fallback; each item
 * is keyed by its canonical string id (C-01) and registered as a hall
 * {@link GameMetadata} so it shows up in the market grid exactly like a ROM card.
 * Installing downloads the {@code .wba} (accelerated URL first, direct raw second),
 * hands it to {@link DexInstaller}, and {@link DexRuntime} loads what is on disk.
 *
 * <p>在线更新（E-08 / A-02）：已安装版本记在 {@code files/apps/<id>/installed.json}
 * （active / previous），索引版本更高时卡片进入「可更新」态；更新只换版本目录、保留上一版
 * 用于自动回滚，{@link AppDataStore} 里的存档与分数与版本无关所以原样保留。
 * {@link #checkForUpdates()} 只比对不下载，并把结果落到 {@code files/market/check-result.json}。
 */
public final class AppLibrary {
    private static final String TAG = "WanbanApps";
    private static final String UA = "WanbanTV/0.4.0.5";
    private static final long MAX_INDEX_BYTES = 1024 * 1024;
    private static final long MAX_DOWNLOAD_BYTES = 32L * 1024 * 1024;

    /** 安装 / 更新成功后的回调（主线程），由大厅用来丢掉旧版本的已加载实例。 */
    public interface InstallHook {
        void onInstalled(String id);
    }

    private static AppLibrary instance;

    public static synchronized AppLibrary load(Context context) {
        if (instance == null) instance = new AppLibrary(context);
        return instance;
    }

    public static AppLibrary get() { return instance; }

    private final Context context;
    private final File filesDir;
    private final tv.wanban.service.market.AppArtwork artwork;
    private final File marketDir;
    private final IndexRequests requests = new IndexRequests();
    private final Map<String, IndexRequests> sourceRequests = new LinkedHashMap<>();
    private final Map<String, SourceIndex> sourceIndexes = new LinkedHashMap<>();
    private final Map<String, String> sourceTexts = new HashMap<>();
    private final Set<String> remoteSources = new HashSet<>(), pendingChecks = new HashSet<>();
    private final Map<String, String> checkErrors = new LinkedHashMap<>();
    private java.util.List<MarketSources.Source> appSources = new ArrayList<>();
    private final File checkFile;
    private volatile MarketSources.Source source;
    private final Handler main;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    /** canonical id → index item. Written on the main thread only. */
    private final Map<String, SourceIndex.Item> entries = new LinkedHashMap<String, SourceIndex.Item>();
    /** 本机已安装包内 manifest 解析出的条目（仅主线程写），与 active 版本同步，运行时只读此表。 */
    private final Map<String, SourceIndex.Item> localItems = new HashMap<String, SourceIndex.Item>();
    /** canonical id → installed.json 事实源（active / previous）。主线程读写。 */
    private final Map<String, AppInstallRecord> records = new HashMap<String, AppInstallRecord>();
    private final Map<String, String> errors = new ConcurrentHashMap<String, String>();
    private final ConcurrentHashMap<String, Job> jobs = new ConcurrentHashMap<String, Job>();
    private volatile View target;
    private volatile String lastIndexText = "";
    private volatile String lastRemoteText = "";
    private final java.util.concurrent.atomic.AtomicInteger dataVersion =
            new java.util.concurrent.atomic.AtomicInteger();
    private volatile InstallHook installHook;
    private volatile boolean checking;
    private volatile String lastCheckError = "";
    private volatile long lastCheckAt;
    private volatile int lastUpdateCount;

    private static final class Job {
        volatile boolean cancelled;
        volatile int percent;
        volatile long lastPost;
        /** true = 已装旧版后的更新（失败不能动 active 目录）；false = 首次安装。 */
        volatile boolean updating;
        volatile boolean verifying;
        SourceIndex.Item packaged;
    }

    private AppLibrary(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.filesDir = this.context.getFilesDir();
        ContentTasks.shared.init(filesDir);
        MarketRefresh.shared.init(filesDir);
        this.artwork = new tv.wanban.service.market.AppArtwork(this.context);
        this.marketDir = new File(filesDir, "market");
        this.checkFile = new File(marketDir, "check-result.json");
        this.main = new Handler(Looper.getMainLooper());
        reconcileInstalled();
        /* 0.5.2.8「先进入，先玩本地的」：本地已装小应用直接用包内 manifest 注册元数据，
         * 不等市场清单；断网 / 市场源未返回也能在大厅看到并启动。 */
        registerLocalInstalledMetadata();
        syncDefaultSource();
        loadCheckResult();
    }

    /** 只在主线程切换源和发布条目，手机端请求也走同一入口。 */
    public void syncDefaultSource() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::syncDefaultSource);
            return;
        }
        MarketSources registry = MarketSources.load(context);
        java.util.List<MarketSources.Source> enabled = new ArrayList<>();
        for (MarketSources.Source s : registry.all()) if (s.enabled && !s.devOnly && s.isAppSource()) enabled.add(s);
        boolean same = enabled.size() == appSources.size();
        for (int i=0; same && i<enabled.size(); i++) same = enabled.get(i).id.equals(appSources.get(i).id)
                && enabled.get(i).manifest.equals(appSources.get(i).manifest);
        if (same) return;
        MarketSources.Source next = registry.appSource();
        for (IndexRequests gate : sourceRequests.values()) gate.cancel();
        sourceRequests.clear(); sourceIndexes.clear(); sourceTexts.clear(); remoteSources.clear();
        pendingChecks.clear(); checkErrors.clear(); appSources = enabled;
        requests.cancel();
        source = next;
        checking = false;
        lastCheckAt = 0;
        lastUpdateCount = 0;
        lastCheckError = "";
        lastIndexText = "";
        lastRemoteText = "";
        removeStaleEntries(java.util.Collections.emptySet());
        entries.clear();
        GameCatalog.invalidate();
        refresh();
        for (MarketSources.Source s : appSources) loadIndex(s, false);
    }

    private void removeStaleEntries(Set<String> keep) {
        for (String id : entries.keySet()) {
            if (!keep.contains(id) && !records.containsKey(id) && !jobs.containsKey(id)) {
                GameRegistry.get().remove(id);
            }
        }
    }

    private void loadIndex(MarketSources.Source src, boolean manual) {
        IndexRequests gate = sourceGate(src.id);
        IndexRequests.Request request = gate.begin(src.id, src.manifest, new File(marketDir, src.id + ".json"));
        pool.execute(() -> {
            String cached = src.isRemote() ? readText(request.cache) : null;
            if (cached != null) {
                SourceIndex index = parseIndex(cached, request.id);
                if (index != null) main.post(() -> {
                    if (gate.accepts(request)) applySource(src, index, cached, true);
                });
            }
            if (!gate.accepts(request)) return;
            String text = src.isAsset() ? readAsset(src.assetPath()) : httpGetText(request.manifest);
            SourceIndex index = parseIndex(text, request.id);
            String error = text == null ? "网络不可用" : index == null ? "市场清单无效" : "";
            if (index != null && src.isRemote() && !text.equals(cached)) {
                try {
                    if (!gate.save(request, text)) error = "市场缓存保存失败";
                } catch (IOException failure) {
                    error = "市场缓存保存失败";
                }
            }
            final String result = error;
            main.post(() -> {
                if (!gate.accepts(request)) return;
                if (index != null) applySource(src, index, text, false);
                MarketRefresh.shared.complete(src.id, src.name, result, index == null ? java.util.Collections.emptyList() : indexIds(index));
                if (manual) {
                    pendingChecks.remove(src.id); checkErrors.put(src.id, result);
                    if (pendingChecks.isEmpty()) {
                        String failure = "";
                        for (Map.Entry<String,String> e : checkErrors.entrySet()) if (!e.getValue().isEmpty()) failure += e.getKey()+"："+e.getValue()+" ";
                        completeCheck(failure.trim());
                    }
                }
                refresh();
                if (!result.isEmpty() && (manual || text != null)) {
                    android.widget.Toast.makeText(context, "市场刷新失败：" + result,
                            android.widget.Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    public void setTarget(View view) { this.target = view; }
    private IndexRequests sourceGate(String id) {
        IndexRequests gate=sourceRequests.get(id);
        if(gate==null){gate=new IndexRequests();sourceRequests.put(id,gate);}return gate;
    }

    /** 大厅与 AppLibrary 共用同一个图片缓存实例，避免双份内存缓存与重复下载。 */
    public tv.wanban.service.market.AppArtwork artwork() { return artwork; }

    /** C-01：按注册元数据的 kind 判定，不再看槽位号段。 */
    public boolean isApp(String id) {
        GameMetadata meta = id == null ? null : GameRegistry.get().find(id);
        return meta != null && GameMetadata.KIND_APP.equals(meta.kind);
    }

    public SourceIndex.Item item(String id) { return id == null ? null : entries.get(id); }

    public String[] sourcesOf(String id) {
        java.util.List<String> out = new ArrayList<>();
        for (MarketSources.Source s : appSources) {
            SourceIndex index = sourceIndexes.get(s.id);
            if (index != null) for (SourceIndex.Item it : index.items) if (id.equals(it.id)) { out.add(s.id); break; }
        }
        return out.toArray(new String[0]);
    }

    /** 本机已安装包内 manifest 对应的条目；未安装或解析失败为 null。 */
    public SourceIndex.Item localItem(String id) { return id == null ? null : localItems.get(id); }

    /** Canonical ids of every item currently in the app source, in manifest order. */
    public String[] entryIds() {
        return entries.keySet().toArray(new String[0]);
    }

    public void setInstallHook(InstallHook hook) { this.installHook = hook; }

    /** 当前生效版本（installed.json 的 active，未安装为 null）。 */
    public String installedVersion(String id) {
        AppInstallRecord rec = id == null ? null : records.get(id);
        return rec == null || rec.active.isEmpty() ? null : rec.active;
    }

    /** 保留用于回滚的上一版；没有返回 null。 */
    public String previousVersion(String id) {
        AppInstallRecord rec = id == null ? null : records.get(id);
        return rec == null || rec.previous.isEmpty() ? null : rec.previous;
    }

    /** 索引里的最新版本；条目不存在返回 null。 */
    public long targetPackageSize(String id) { SourceIndex.Item target=item(id);return target==null?0:target.size; }

    public String latestVersion(String id) {
        SourceIndex.Item item = item(id);
        return item == null ? null : item.version;
    }

    /**
     * 五态：MISSING / DOWNLOADING / READY / UPDATABLE / FAILED。
     *
     * <p>已装版本目录有效时以 active 与索引比对：低于索引→UPDATABLE，相等或更高→READY
     * （指数回退时不降级，旧版继续可玩）。更新失败但旧版仍在时保持 UPDATABLE，仅卡片文案提示失败。
     */
    public int state(String id) {
        SourceIndex.Item item = item(id);
        if (jobs.containsKey(id)) return HallCardText.DOWNLOADING;
        if (item == null) {
            /* 清单尚未解析或离线缺条目时，本机已安装目录完整即可玩。 */
            String active = installedVersion(id);
            if (active != null && DexInstaller.isInstalled(filesDir, id, active)) {
                return HallCardText.READY;
            }
            return errors.containsKey(id) ? HallCardText.FAILED : HallCardText.MISSING;
        }
        String active = installedVersion(id);
        if (active != null && DexInstaller.isInstalled(filesDir, item.id, active)) {
            return AppUpdatePolicy.state(active, item.version);
        }
        return errors.containsKey(id) ? HallCardText.FAILED : HallCardText.MISSING;
    }

    public int percent(String id) {
        Job job = jobs.get(id);
        return job == null ? 0 : job.percent;
    }

    public String error(String id) {
        String text = errors.get(id);
        return text == null ? "" : text;
    }

    public String cardText(String id) {
        SourceIndex.Item item = item(id);
        if (item == null) return "";
        Job job = jobs.get(id);
        return HallCardText.app(state(id), installedVersion(id), item.version, item.size,
                percent(id), job != null && job.updating, error(id));
    }

    /**
     * 启动前准备：READY 直接可玩；UPDATABLE 的旧版也可玩（返回 true，不自动下载）；
     * 未安装 / 安装失败才真正开始首次安装（返回 false 表示开始下载了）。
     */
    public boolean prepare(String id) {
        SourceIndex.Item item = item(id);
        if (item == null) {
            String active = installedVersion(id);
            return active != null && DexInstaller.isInstalled(filesDir, id, active);
        }
        int st = state(id);
        if (st == HallCardText.READY || st == HallCardText.UPDATABLE) return true;
        if (jobs.containsKey(id)) return false;
        startInstall(item);
        return false;
    }

    /**
     * 显式更新（手动确认）：只对 UPDATABLE 起下载；已最新直接返回 true。
     * 返回 false 表示已开始下载（或已有任务在跑）。
     */
    public boolean update(String id) {
        SourceIndex.Item item = item(id);
        if (item == null) return false;
        int st = state(id);
        if (st == HallCardText.READY) return true;
        if (jobs.containsKey(id)) return false;
        if (st != HallCardText.UPDATABLE) return prepare(id);
        startInstall(item);
        return false;
    }

    private void startInstall(final SourceIndex.Item item) {
        if (!ContentTasks.shared.acquire(item.id, item.sourceId, item.version)) return;
        errors.remove(item.id);
        final Job job = new Job();
        job.updating = installedVersion(item.id) != null;
        if (jobs.putIfAbsent(item.id, job) != null) return;
        pool.execute(new Runnable() {
            @Override public void run() { runInstall(item.id, item, job); }
        });
        refresh();
    }

    public boolean cancel(String id) {
        Job job = jobs.get(id);
        if (job == null || job.verifying) return false;
        job.cancelled = true;
        refresh();
        return true;
    }

    /** 移除应用包，默认保留存档；显式清档在设置的存档管理页执行。 */
    public boolean remove(String id) {
        if (id == null) return false;
        Job job = jobs.get(id);
        if (job != null) return false;
        try { new tv.wanban.service.backup.BackupManager(context).rememberInstalled(id); }
        catch (java.io.IOException bad) { errors.put(id,"存档保护失败："+bad.getMessage()); return false; }
        errors.remove(id);
        records.remove(id);
        localItems.remove(id);
        if (entries.containsKey(id)) ensureMetadata(id, entries.get(id));
        else GameRegistry.get().remove(id);
        GameCatalog.invalidate();
        boolean deleted = DexInstaller.deleteApp(filesDir, id);
        ContentTasks.shared.forget(id);
        refresh();
        return deleted;
    }

    /* ---------------- online update (check / rollback) ---------------- */

    /**
     * 显式检查更新：重拉清单、只比对不下载，结果落盘到 check-result.json。
     * 返回 false 表示正在检查或没有可用源。
     */
    public boolean checkForUpdates() { return checkForUpdates(null); }

    public boolean checkForUpdates(java.util.Collection<String> sourceIds) {
        if (checking || appSources.isEmpty()) return false;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            return main.post(() -> checkForUpdates(sourceIds));
        }
        checking = true;
        lastCheckError = "";
        refresh();
        pendingChecks.clear(); checkErrors.clear();
        for (MarketSources.Source s : appSources) if(sourceIds==null||sourceIds.contains(s.id)) pendingChecks.add(s.id);
        if(pendingChecks.isEmpty()){checking=false;return false;}
        for (MarketSources.Source s : appSources) if(pendingChecks.contains(s.id)) loadIndex(s, true);
        return true;
    }

    public boolean retrySource(String id) {
        if (checking) return false;
        for (MarketSources.Source s : appSources) if (s.id.equals(id)) {
            checking=true; pendingChecks.add(id); checkErrors.clear(); loadIndex(s,true); return true;
        }
        return false;
    }

    private void completeCheck(String error) {
        checking = false;
        lastCheckAt = System.currentTimeMillis();
        lastCheckError = error == null ? "" : error;
        lastUpdateCount = countUpdatable();
        saveCheckResult();
        refresh();
    }

    private int countUpdatable() {
        int count = 0;
        for (String id : entries.keySet()) {
            if (state(id) == HallCardText.UPDATABLE) count++;
        }
        return count;
    }

    public boolean checking() { return checking; }

    public long lastCheckAt() { return lastCheckAt; }

    public String lastCheckError() { return lastCheckError == null ? "" : lastCheckError; }

    public int lastUpdateCount() { return lastUpdateCount; }

    /** 当前索引下可更新的小应用数量（实时比对，供设置页行取值）。 */
    public int updateCount() { return countUpdatable(); }

    /**
     * 自动回滚：把 active 切回保留的上一版并落盘，返回回滚到的版本（失败返回 null）。
     * 只改 installed.json，不删任何目录、不碰存档；下一次更新成功后再按规则清理旧目录。
     */
    public String rollback(String id) {
        AppInstallRecord rec = id == null ? null : records.get(id);
        if (rec == null || rec.previous.isEmpty()) return null;
        SourceIndex.Item previous = DexInstaller.installedItem(filesDir, id, rec.previous);
        if (previous == null) return null;
        AppInstallRecord next = new AppInstallRecord(rec.previous, "", rec.sourceId, rec.installedAt);
        if (!saveRecord(id, next)) return null;
        localItems.put(id, previous);
        ensureMetadata(id, previous);
        GameCatalog.invalidate();
        refresh();
        return rec.previous;
    }

    /* ---------------- installed.json migration ---------------- */

    /**
     * 启动时对齐磁盘事实：有 installed.json 且 active 目录完好就用它；老用户只有版本目录时
     * 选最高且完好的版本补写记录；记录里的 active 目录坏了则回退到前一版或其余完好版本。
     */
    private void reconcileInstalled() {
        records.clear();
        File apps = new File(filesDir, "apps");
        File[] dirs = apps.listFiles();
        if (dirs == null) return;
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            String id = dir.getName();
            if (id.startsWith(".") || "dexopt".equals(id)) continue;
            AppInstallRecord rec = AppInstallRecord.parse(readText(DexInstaller.recordFile(filesDir, id)));
            SourceIndex.Item active = rec == null ? null : DexInstaller.installedItem(filesDir, id, rec.active);
            if (active != null) {
                records.put(id, rec);
                localItems.put(id, active);
                continue;
            }
            SourceIndex.Item best = rec == null ? null : DexInstaller.installedItem(filesDir, id, rec.previous);
            if (best == null) {
                File[] versions = dir.listFiles();
                if (versions == null) continue;
                for (File v : versions) {
                    if (!v.isDirectory() || v.getName().startsWith(".")) continue;
                    SourceIndex.Item item = DexInstaller.installedItem(filesDir, id, v.getName());
                    if (item != null && (best == null || compareVersion(item.version, best.version) > 0)) {
                        best = item;
                    }
                }
            }
            if (best != null) {
                AppInstallRecord healed = new AppInstallRecord(best.version, "",
                        rec == null ? "" : rec.sourceId, rec == null ? 0L : rec.installedAt);
                if (saveRecord(id, healed)) localItems.put(id, best);
            }
        }
    }

    private boolean saveRecord(String id, AppInstallRecord record) {
        if (!AtomicText.write(DexInstaller.recordFile(filesDir, id), record.toJson())) {
            errors.put(id, "安装记录保存失败");
            Log.e(TAG, "cannot commit installed.json: " + id);
            return false;
        }
        records.put(id, record);
        return true;
    }

    private void registerLocalInstalledMetadata() {
        for (SourceIndex.Item item : localItems.values()) ensureMetadata(item.id, item);
    }

    private void loadCheckResult() {
        String text = readText(checkFile);
        if (text == null) return;
        try {
            Map<String, Object> root = MiniJson.parseObject(text);
            if (source == null || !source.id.equals(MiniJson.str(root, "sourceId", ""))) return;
            lastCheckAt = MiniJson.number(root, "checkedAt", 0L);
            lastUpdateCount = (int) MiniJson.number(root, "updates", 0L);
            lastCheckError = MiniJson.str(root, "error", "");
        } catch (Exception ignored) {
            /* 结果文件坏了只当没检查过，不阻塞启动 */
        }
    }

    private void saveCheckResult() {
        String error = lastCheckError == null ? "" : lastCheckError;
        error = error.replace("\\", "\\\\").replace("\"", "\\\"");
        AtomicText.write(checkFile, "{\"sourceId\":\"" + source.id + "\",\"checkedAt\":" + lastCheckAt + ",\"updates\":" + lastUpdateCount
                + ",\"error\":\"" + error + "\"}");
    }

    /* ---------------- install job (background thread) ---------------- */

    private void runInstall(final String slot, final SourceIndex.Item item, final Job job) {
        String error = null;
        boolean installed = false;
        File part = DexInstaller.partFile(filesDir, item.id);
        try {
            delete(part);
            File parent = part.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            boolean ok = false;
            IOException last = null;
            String[] urls = {item.url, item.urlFallback};
            for (int i = 0; i < urls.length && !ok; i++) {
                if (job.cancelled) break;
                if (i > 0 && urls[i].equals(urls[0])) break;
                if (urls[i].isEmpty()) continue;
                try {
                    download(urls[i], part, item.size, job);
                    ok = true;
                } catch (IOException failure) {
                    last = failure;
                    delete(part);
                }
            }
            if (job.cancelled) {
                error = null;
            } else if (!ok) {
                error = last == null || last.getMessage() == null ? "下载失败" : last.getMessage();
            } else {
                job.verifying = true;
                ContentTasks.shared.update(item.id, ContentTasks.VERIFYING, 100, "");
                refresh();
                DexInstaller.install(part, item, filesDir);
                installed = true;
                job.packaged = DexInstaller.installedItem(filesDir, item.id, item.version);
            }
        } catch (DexInstaller.InstallException failure) {
            error = describe(failure);
            Log.e(TAG, "install " + item.id + " rejected: " + failure.code + " " + failure.getMessage());
        } catch (Exception failure) {
            error = "安装失败";
            Log.e(TAG, "install " + item.id + " failed", failure);
        } finally {
            delete(part);
        }
        final String finalError = error;
        final boolean done = installed;
        main.post(new Runnable() {
            @Override public void run() {
                if (!jobs.remove(slot, job)) return;
                if (done && !job.cancelled && job.packaged != null) {
                    applyInstalled(job.packaged, item.sourceId, job);
                } else {
                    if (done) discardNewVersion(item);
                    if (!job.cancelled) errors.put(slot, finalError == null ? "清单无效" : finalError);
                }
                if (!records.containsKey(slot) && !entries.containsKey(slot)) {
                    GameRegistry.get().remove(slot);
                    GameCatalog.invalidate();
                }
                boolean ready = done && !job.cancelled && item.version.equals(installedVersion(slot))
                        && DexInstaller.isInstalled(filesDir,slot,item.version);
                ContentTasks.shared.update(slot, job.cancelled ? ContentTasks.CANCELLED : ready ? ContentTasks.READY : ContentTasks.FAILED,
                        ready ? 100 : 0, error(slot));
                refresh();
            }
        });
    }

    /**
     * 安装 / 更新成功后的落账（主线程）：刷盘存档 → 切 installed.json（previous=旧 active）
     * → 清理旧版本（只留 active + previous）→ 通知大厅 evict 旧实例。
     */
    private void applyInstalled(SourceIndex.Item item, String sourceId, Job job) {
        AppDataStore.commit(context, item.id);
        String previous = null;
        if (job.updating && !item.version.equals(installedVersion(item.id))) {
            previous = installedVersion(item.id);
        }
        AppInstallRecord rec = new AppInstallRecord(item.version, previous, sourceId,
                System.currentTimeMillis());
        if (!saveRecord(item.id, rec)) {
            discardNewVersion(item);
            return;
        }
        localItems.put(item.id, item);
        errors.remove(item.id);
        Set<String> keep = new HashSet<String>();
        keep.add(item.version);
        if (previous != null) keep.add(previous);
        DexInstaller.pruneVersions(filesDir, item.id, keep);
        /* v0.5.4.2：原地更新后按新清单回写注册表（新增 input.actions 如 menu 原地更新即生效，不用重装）。 */
        ensureMetadata(item.id, item);
        GameCatalog.invalidate();
        InstallHook hook = installHook;
        if (hook != null) hook.onInstalled(item.id);
        refresh();
    }

    private void download(String url, File part, long expected, Job job) throws IOException {
        HttpURLConnection connection = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", UA);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) {
                throw new IOException("返回网页而非安装包");
            }
            long total = connection.getContentLength() > 0 ? connection.getContentLength() : expected;
            in = connection.getInputStream();
            out = new FileOutputStream(part);
            byte[] buffer = new byte[32768];
            long done = 0;
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (job.cancelled) throw new IOException("已取消");
                out.write(buffer, 0, got);
                done += got;
                if (done > MAX_DOWNLOAD_BYTES) throw new IOException("安装包过大");
                if (total > 0) {
                    int shown = (int) Math.min(99L, done * 100L / total);
                    if (shown != job.percent) {
                        job.percent = shown;
                        ContentTasks.shared.update(jobId(job), ContentTasks.DOWNLOADING, shown, "");
                        long now = SystemClock.uptimeMillis();
                        if (now - job.lastPost >= 200) {
                            job.lastPost = now;
                            main.post(new Runnable() { @Override public void run() { refresh(); } });
                        }
                    }
                }
            }
            out.flush();
        } finally {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    static String describe(DexInstaller.InstallException failure) {
        String code = failure.code == null ? "" : failure.code;
        switch (code) {
            case "size-mismatch": return "安装包大小不符";
            case "sha-mismatch": return "安装包校验失败";
            case "bad-zip": return "安装包损坏";
            case "zip-slip": return "安装包含非法路径";
            case "zip-bomb": return "安装包超限";
            case "bad-content": return "安装包含禁止内容";
            case "bad-manifest": return "清单无效";
            case "bad-schema": return "清单版本不支持";
            case "bad-id": return "应用 ID 非法";
            case "bad-dex": return "dex 损坏";
            case "sdk-bundled": return "安装包误含 SDK 类";
            case "bad-entry": return "入口类缺失";
            default: return "安装失败";
        }
    }

    /* ---------------- index refresh ---------------- */

    private String jobId(Job job) {
        for (Map.Entry<String,Job> e : jobs.entrySet()) if (e.getValue()==job) return e.getKey();
        return "";
    }

    private static java.util.List<String> indexIds(SourceIndex index) {
        java.util.List<String> ids=new ArrayList<>();
        for(SourceIndex.Item it:index.items) if(it.apiVersion<=SourceIndex.HOST_SDK_VERSION)ids.add(it.id);
        return ids;
    }

    private void applySource(MarketSources.Source src, SourceIndex index, String text, boolean cache) {
        if (cache && remoteSources.contains(src.id)) return;
        if (cache) MarketRefresh.shared.baseline(src.id,indexIds(index));
        if (!cache) remoteSources.add(src.id);
        if (text.equals(sourceTexts.get(src.id))) return;
        sourceIndexes.put(src.id,index); sourceTexts.put(src.id,text);
        java.util.List<SourceIndex.Item> merged = new ArrayList<>(); Set<String> seen=new HashSet<>();
        for(MarketSources.Source s:appSources) {
            SourceIndex part=sourceIndexes.get(s.id);
            if(part!=null)for(SourceIndex.Item it:part.items)if(seen.add(it.id))merged.add(it);
        }
        applyItems(merged);
    }

    /** 后台线程：只解析 JSON，不碰大厅注册表与界面状态。 */
    private SourceIndex parseIndex(String text, String sourceId) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            SourceIndex index = SourceIndex.parseSource(text, sourceId);
            for (SourceIndex.Item item : index.items) {
                if (item.apiVersion <= SourceIndex.HOST_SDK_VERSION) return index;
            }
            return index.items.isEmpty() ? index : null;
        } catch (Exception error) {
            Log.e(TAG, "index rejected: " + error.getMessage());
            return null;
        }
    }

    /** Main thread. Registers new items; skips downgrades and incompatible SDK versions. */
    private void applyIndex(SourceIndex index, String text, boolean fromCache) {
        if (index == null || text == null) return;
        if (fromCache && !lastRemoteText.isEmpty()) return;
        if (text.equals(lastIndexText)) return;
        for (String warning : index.warnings) Log.w(TAG, "index: " + warning);
        lastIndexText = text;
        if (!fromCache) lastRemoteText = text;
        applyItems(index.items);
    }

    private void applyItems(java.util.List<SourceIndex.Item> items) {
        Map<String, SourceIndex.Item> next = new LinkedHashMap<String, SourceIndex.Item>();
        for (SourceIndex.Item item : items) {
            if (item.apiVersion > SourceIndex.HOST_SDK_VERSION) continue;
            SourceIndex.Item old = entries.get(item.id);
            if (old != null && compareVersion(old.version, item.version) > 0) {
                next.put(item.id, old);
                continue;
            }
            next.put(item.id, item);
            if (!records.containsKey(item.id)) ensureMetadata(item.id, item);
        }
        removeStaleEntries(next.keySet());
        entries.clear();
        entries.putAll(next);
        java.util.Set<String> imageUrls = new java.util.HashSet<String>();
        for (SourceIndex.Item item : entries.values()) {
            addImageUrl(imageUrls, item.iconUrl);
            addImageUrl(imageUrls, item.iconUrlFallback);
            addImageUrl(imageUrls, item.coverUrl);
            addImageUrl(imageUrls, item.coverUrlFallback);
            imageUrls.addAll(item.screenshots.urls);
            imageUrls.addAll(item.screenshots.fallbacks);
        }
        artwork.prune(imageUrls);
        GameCatalog.invalidate();
        refresh();
    }

    private static void addImageUrl(java.util.Set<String> urls, String url) {
        if (url != null && !url.isEmpty()) urls.add(url);
    }

    public int dataVersion() { return dataVersion.get(); }

    public boolean downloading() { return !jobs.isEmpty(); }

    private void ensureMetadata(String id, SourceIndex.Item item) {
        /* v0.5.4.2：同 id 一律 upsert（GameRegistry 原地替换元数据与输入声明）。
         * 旧实现「已注册就早退」会让小应用原地更新后新增的 input.actions（如 menu）不生效。 */
        int devices = GameMetadata.DEV_REMOTE | GameMetadata.DEV_KEYBOARD | GameMetadata.DEV_GAMEPAD;
        int required = GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM;
        int padButtons = GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM;
        String confirmLabel = "确认", secondLabel = "";
        InputSpec input = item.input;
        if (input != null) {
            if (input.pointer().needsPointer()) devices |= GameMetadata.DEV_MOUSE;
            int actions = 0, pads = 0;
            boolean moves = false, confirm = false, secondary = false, pause = false;
            for (String token : input.actions()) {
                if (InputActions.isMove(token)) moves = true;
                else if (InputActions.CONFIRM.equals(token)) confirm = true;
                else if (InputActions.SECONDARY.equals(token)) secondary = true;
                else if (InputActions.PAUSE.equals(token)) pause = true;
            }
            if (moves) { actions |= GameMetadata.NEED_DPAD; pads |= GameMetadata.PAD_DPAD; }
            if (confirm) { actions |= GameMetadata.NEED_CONFIRM; pads |= GameMetadata.PAD_CONFIRM; }
            if (secondary) { actions |= GameMetadata.NEED_SECOND_ACTION; pads |= GameMetadata.PAD_SECOND; }
            if (pause) pads |= GameMetadata.PAD_START;
            /* v0.5.2.2：标准手柄扩展键 / 显式 input.buttons 以声明为准。 */
            int declared = input.padBits();
            if (declared != 0) pads = declared;
            if (actions != 0) required = actions;
            if (pads != 0) padButtons = pads;
            Map<String, String> labels = input.labels();
            if (labels.containsKey(InputActions.CONFIRM)) confirmLabel = labels.get(InputActions.CONFIRM);
            if (labels.containsKey(InputActions.SECONDARY)) secondLabel = labels.get(InputActions.SECONDARY);
        }
        int layout = item.immersive() ? GameMetadata.LAYOUT_IMMERSIVE : GameMetadata.LAYOUT_CENTERED;
        GameMetadata.Pad pad = GameMetadata.pad(padButtons, confirmLabel, secondLabel,
                GameMetadata.SECOND_KEY_NONE, "",
                input == null ? java.util.Collections.<String>emptyList() : input.turboDefault(),
                input == null ? java.util.Collections.<String>emptyList() : input.turboCore());
        GameMetadata meta = new GameMetadata(id, GameMetadata.KIND_APP, item.name, glyph(item.name),
                devices, layout, required, null, pad);
        InputSpec spec = input != null ? input : InputSpec.fromMetadata(meta);
        /* 更新后新版可能改名 / 改输入声明 / 改能力列表：同 id 原地替换，不能跳过旧条目。 */
        GameRegistry.get().upsert(meta, spec);
        Log.i(TAG, "registered app " + item.id + " (" + item.version + ")");
    }

    private static String glyph(String name) {
        if (name == null || name.isEmpty()) return "应";
        return name.length() <= 2 ? name : name.substring(0, 1);
    }

    /** a.b.c compare; non-numeric parts count as 0. */
    static int compareVersion(String a, String b) {
        return AppUpdatePolicy.compareVersion(a, b);
    }

    private String httpGetText(String url) {
        HttpURLConnection connection = null;
        InputStream in = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", UA);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) return null;
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) return null;
            in = connection.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (out.size() + got > MAX_INDEX_BYTES) return null;
                out.write(buffer, 0, got);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.w(TAG, "index fetch failed: " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    private String readAsset(String path) {
        InputStream in = null;
        try {
            in = context.getAssets().open(path);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.e(TAG, "asset " + path + " unreadable: " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private static String readText(File file) {
        if (file == null || !file.isFile()) return null;
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private void discardNewVersion(SourceIndex.Item item) {
        if (!item.version.equals(installedVersion(item.id)) && !item.version.equals(previousVersion(item.id))) {
            DexInstaller.deleteVersion(filesDir, item.id, item.version);
        }
    }

    private static void delete(File file) {
        if (file != null && file.exists()) //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    private void refresh() {
        dataVersion.incrementAndGet();
        View view = target;
        if (view != null) view.postInvalidate();
    }
}
