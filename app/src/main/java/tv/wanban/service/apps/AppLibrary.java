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
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceIndex;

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
    private volatile File cacheFile;
    private final File checkFile;
    private volatile MarketSources.Source source;
    private final Handler main;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    /** canonical id → index item. Written on the main thread only. */
    private final Map<String, SourceIndex.Item> entries = new LinkedHashMap<String, SourceIndex.Item>();
    /** 本机已安装包内 manifest 解析出的条目（仅主线程写），供离线无索引条目时启动回退。 */
    private final Map<String, SourceIndex.Item> localItems = new HashMap<String, SourceIndex.Item>();
    /** canonical id → installed.json 事实源（active / previous）。主线程读写。 */
    private final Map<String, AppInstallRecord> records = new HashMap<String, AppInstallRecord>();
    private final Map<String, String> errors = new ConcurrentHashMap<String, String>();
    private final Map<String, Job> jobs = new ConcurrentHashMap<String, Job>();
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
        volatile String previous;
    }

    private AppLibrary(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.filesDir = this.context.getFilesDir();
        this.artwork = new tv.wanban.service.market.AppArtwork(this.context);
        this.marketDir = new File(filesDir, "market");
        this.checkFile = new File(marketDir, "check-result.json");
        this.main = new Handler(Looper.getMainLooper());
        reconcileInstalled();
        /* 0.5.2.8「先进入，先玩本地的」：本地已装小应用直接用包内 manifest 注册元数据，
         * 不等市场清单；断网 / 市场源未返回也能在大厅看到并启动。 */
        registerLocalInstalledMetadata();
        loadCheckResult();
        MarketSources sources = MarketSources.load(this.context);
        this.source = sources.appSource();
        this.cacheFile = source == null ? null : new File(marketDir, source.id + ".json");
        if (source == null) return;
        loadIndexFromSource();
    }

    /** 后台读缓存 + 拉远端；构造时与切换默认源后复用同一段逻辑。 */
    private void loadIndexFromSource() {
        final MarketSources.Source src = this.source;
        final File cache = this.cacheFile;
        if (src == null || cache == null) return;
        /* 0.5.2.8：市场清单读盘与 JSON 解析放后台线程，主线程只提交解析好的结果；
         * 缓存先于远端提交，远端拿到后再覆盖，避免旧缓存盖新数据。 */
        pool.execute(new Runnable() {
            @Override public void run() {
                String text = src.isAsset() ? readAsset(src.assetPath()) : readText(cache);
                final SourceIndex parsed = text == null ? null : parseIndex(text);
                final String cachedText = text;
                if (parsed != null) {
                    main.post(new Runnable() {
                        @Override public void run() { applyIndex(parsed, cachedText, true); }
                    });
                }
                if (src.isRemote()) refreshRemote();
            }
        });
    }

    /**
     * D-061：设置页 / 手机 H5 切换默认市场源后，让市场库跟随新的默认源重新拉清单。
     * 已安装小应用记录不动，仅清空市场索引并重新从缓存 + 远端载入。
     */
    public synchronized void syncDefaultSource() {
        MarketSources sources = MarketSources.load(this.context);
        MarketSources.Source next = sources.appSource();
        if (next == null) return;
        MarketSources.Source current = this.source;
        if (current != null && current.id.equals(next.id) && current.manifest.equals(next.manifest)
                && (cacheFile != null)) return;
        this.source = next;
        this.cacheFile = new File(marketDir, next.id + ".json");
        lastIndexText = "";
        lastRemoteText = "";
        entries.clear();
        main.post(new Runnable() { @Override public void run() { refresh(); } });
        loadIndexFromSource();
    }

    public void setTarget(View view) { this.target = view; }

    /** 大厅与 AppLibrary 共用同一个图片缓存实例，避免双份内存缓存与重复下载。 */
    public tv.wanban.service.market.AppArtwork artwork() { return artwork; }

    /** C-01：按注册元数据的 kind 判定，不再看槽位号段。 */
    public boolean isApp(String id) {
        GameMetadata meta = id == null ? null : GameRegistry.get().find(id);
        return meta != null && GameMetadata.KIND_APP.equals(meta.kind);
    }

    public SourceIndex.Item item(String id) { return id == null ? null : entries.get(id); }

    /** 本机已安装包内 manifest 对应的条目（市场索引缺失时的启动回退）；未安装或解析失败为 null。 */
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
        if (item == null) {
            /* 清单尚未解析或离线缺条目时，本机已安装目录完整即可玩。 */
            String active = installedVersion(id);
            if (active != null && DexInstaller.isInstalled(filesDir, id, active)) {
                return HallCardText.READY;
            }
            return errors.containsKey(id) ? HallCardText.FAILED : HallCardText.MISSING;
        }
        if (jobs.containsKey(id)) return HallCardText.DOWNLOADING;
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
        errors.remove(item.id);
        final Job job = new Job();
        job.previous = installedVersion(item.id);
        job.updating = job.previous != null;
        jobs.put(item.id, job);
        pool.execute(new Runnable() {
            @Override public void run() { runInstall(item.id, item, job); }
        });
        refresh();
    }

    public boolean cancel(String id) {
        Job job = jobs.get(id);
        if (job == null) return false;
        job.cancelled = true;
        refresh();
        return true;
    }

    /** 移除小应用：删包目录、所有版本、存档与数据目录（卸载才清存档，更新不走这里）。 */
    public boolean remove(String id) {
        if (id == null) return false;
        Job job = jobs.get(id);
        if (job != null) job.cancelled = true;
        errors.remove(id);
        records.remove(id);
        localItems.remove(id);
        boolean deleted = DexInstaller.deleteApp(filesDir, id);
        AppDataStore.clear(context, id);
        refresh();
        return deleted;
    }

    /* ---------------- online update (check / rollback) ---------------- */

    /**
     * 显式检查更新：重拉清单、只比对不下载，结果落盘到 check-result.json。
     * 返回 false 表示正在检查或没有可用源。
     */
    public boolean checkForUpdates() {
        if (checking) return false;
        if (source == null) return false;
        checking = true;
        lastCheckError = "";
        refresh();
        if (!source.isRemote()) {
            main.post(new Runnable() {
                @Override public void run() { completeCheck(""); }
            });
            return true;
        }
        final String url = source.manifest;
        pool.execute(new Runnable() {
            @Override public void run() {
                final String text = httpGetText(url);
                final SourceIndex parsed = text == null ? null : parseIndex(text);
                if (text != null && parsed != null) writeText(cacheFile, text);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (text == null || parsed == null) {
                            completeCheck("网络不可用");
                        } else {
                            applyIndex(parsed, text, false);
                            completeCheck("");
                        }
                    }
                });
            }
        });
        return true;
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
        if (!DexInstaller.isInstalled(filesDir, id, rec.previous)) return null;
        AppInstallRecord next = new AppInstallRecord(rec.previous, "", rec.sourceId, rec.installedAt);
        records.put(id, next);
        writeText(DexInstaller.recordFile(filesDir, id), next.toJson());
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
            if (rec != null && DexInstaller.isInstalled(filesDir, id, rec.active)) {
                records.put(id, rec);
                continue;
            }
            String best = null;
            if (rec != null && DexInstaller.isInstalled(filesDir, id, rec.previous)) {
                best = rec.previous;
            }
            File[] versions = dir.listFiles();
            if (versions != null) {
                for (File v : versions) {
                    if (!v.isDirectory()) continue;
                    String version = v.getName();
                    if (version.startsWith(".")) continue;
                    if (!DexInstaller.isInstalled(filesDir, id, version)) continue;
                    if (best == null || compareVersion(version, best) > 0) best = version;
                }
            }
            if (best != null) {
                AppInstallRecord healed = new AppInstallRecord(best, "",
                        rec == null ? "" : rec.sourceId, rec == null ? 0L : rec.installedAt);
                records.put(id, healed);
                writeText(DexInstaller.recordFile(filesDir, id), healed.toJson());
            }
        }
    }

    /** 用本机已安装目录里的 manifest.json 注册元数据；幂等，市场清单后到会原地更新版本信息。 */
    private void registerLocalInstalledMetadata() {
        for (Map.Entry<String, AppInstallRecord> row : records.entrySet()) {
            String id = row.getKey();
            if (id == null || GameRegistry.get().find(id) != null) continue;
            String active = row.getValue().active;
            if (active == null || active.isEmpty()) continue;
            String text = readText(new File(DexInstaller.appDir(filesDir, id, active), "manifest.json"));
            if (text == null) continue;
            try {
                SourceIndex.Item pkg = SourceIndex.parsePackageItem(text);
                localItems.put(id, pkg);
                ensureMetadata(id, pkg);
            } catch (Exception bad) {
                Log.w(TAG, "local package manifest ignored: " + id + " " + bad.getMessage());
            }
        }
    }

    private void loadCheckResult() {
        String text = readText(checkFile);
        if (text == null) return;
        try {
            Map<String, Object> root = MiniJson.parseObject(text);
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
        writeText(checkFile, "{\"checkedAt\":" + lastCheckAt + ",\"updates\":" + lastUpdateCount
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
                DexInstaller.install(part, item, filesDir);
                if (job.cancelled) {
                    /* 覆盖安装后才发现取消：只撤掉刚下的版本，旧版目录与存档不能动。 */
                    if (job.updating) {
                        if (!item.version.equals(job.previous)) {
                            DexInstaller.deleteVersion(filesDir, item.id, item.version);
                        }
                    } else {
                        DexInstaller.deleteApp(filesDir, item.id);
                    }
                } else {
                    installed = true;
                }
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
        final boolean cancelled = job.cancelled;
        final boolean done = installed;
        main.post(new Runnable() {
            @Override public void run() {
                jobs.remove(slot, job);
                if (done) {
                    applyInstalled(item, job);
                } else if (finalError != null && !cancelled) {
                    errors.put(slot, finalError);
                }
                refresh();
            }
        });
    }

    /**
     * 安装 / 更新成功后的落账（主线程）：刷盘存档 → 切 installed.json（previous=旧 active）
     * → 清理旧版本（只留 active + previous）→ 通知大厅 evict 旧实例。
     */
    private void applyInstalled(SourceIndex.Item item, Job job) {
        localItems.put(item.id, item);
        AppDataStore.commit(context, item.id);
        String previous = null;
        if (job.updating && job.previous != null && !item.version.equals(job.previous)) {
            previous = job.previous;
        }
        AppInstallRecord rec = new AppInstallRecord(item.version, previous, item.sourceId,
                System.currentTimeMillis());
        records.put(item.id, rec);
        writeText(DexInstaller.recordFile(filesDir, item.id), rec.toJson());
        errors.remove(item.id);
        Set<String> keep = new HashSet<String>();
        keep.add(item.version);
        if (previous != null) keep.add(previous);
        DexInstaller.pruneVersions(filesDir, item.id, keep);
        /* v0.5.4.2：原地更新后按新清单回写注册表（新增 input.actions 如 menu 原地更新即生效，不用重装）。 */
        ensureMetadata(item.id, item);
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
                        long now = SystemClock.uptimeMillis();
                        if (now - job.lastPost > 120) {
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

    private void refreshRemote() {
        final String url = source.manifest;
        pool.execute(new Runnable() {
            @Override public void run() {
                String text = httpGetText(url);
                if (text == null || text.equals(lastIndexText)) return;
                final SourceIndex parsed = parseIndex(text);
                if (parsed == null) return;
                writeText(cacheFile, text);
                main.post(new Runnable() {
                    @Override public void run() { applyIndex(parsed, text, false); }
                });
            }
        });
    }

    /** 后台线程：只解析 JSON，不碰大厅注册表与界面状态。 */
    private SourceIndex parseIndex(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            return SourceIndex.parseSource(text, source.id);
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
        Map<String, SourceIndex.Item> next = new LinkedHashMap<String, SourceIndex.Item>();
        for (SourceIndex.Item item : index.items) {
            if (item.apiVersion > SourceIndex.HOST_SDK_VERSION) continue;
            SourceIndex.Item old = entries.get(item.id);
            if (old != null && compareVersion(old.version, item.version) > 0) continue;
            next.put(item.id, item);
            ensureMetadata(item.id, item);
        }
        entries.clear();
        entries.putAll(next);
        java.util.Set<String> imageUrls = new java.util.HashSet<String>();
        for (SourceIndex.Item item : entries.values()) {
            addImageUrl(imageUrls, item.iconUrl);
            addImageUrl(imageUrls, item.iconUrlFallback);
            addImageUrl(imageUrls, item.coverUrl);
            addImageUrl(imageUrls, item.coverUrlFallback);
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

    private static void writeText(File file, String text) {
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(file.getAbsolutePath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } finally {
                out.close();
            }
            if (file.exists()) file.delete();
            if (!tmp.renameTo(file)) Log.w(TAG, "cache rename failed");
        } catch (IOException error) {
            Log.w(TAG, "cache write failed: " + error);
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
