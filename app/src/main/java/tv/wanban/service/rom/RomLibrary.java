package tv.wanban.service.rom;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.IndexRequests;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesHeader;

/**
 * A5.1 / A5.2: the white-listed FC library and the state machine behind each card.
 *
 * <p>C-01：条目身份直接用清单里的字符串 slug（如 {@code contra}），不再有数字槽位与
 * {@code 100+} 映射表；行顺序即清单 {@code items[]} 顺序。Nothing here invents a capability:
 * a card is either 未下载 / 下载中 / 就绪 / 失败, and 就绪 is only reported when the file on disk
 * matches the byte count the index promised.
 *
 * <p>v0.5.4.2 多源合并：{@code assets/market/sources.json} 声明两个 FC 市场源——
 * {@code fc-rom1}（FC 游戏 · 精选，92 条，默认开，声明在前）与 {@code fc-rom}（FC 游戏 · 全量，
 * 856 条，默认关）。{@link #sources} 只取启用的 FC 源，按声明顺序合并：同 id 只保留先出现
 * 来源的条目（精选优先），其余来源只记进 {@code sourceIds} 供市场按源筛选。
 *
 * <p>下载与源解耦（D-058「先进入、先玩本地的」）：下载完成的 ROM 记进 {@code files/nes/rom/installed.json}
 * （{@link #local}），关闭 FC 市场源后市场不再展示其条目，但已下载的仍留在「我的」可玩；
 * 重新打开源后市场恢复展示，已下载状态按磁盘文件判定。
 */
public final class RomLibrary {
    private static final String TAG = "WanbanRom";
    private static final String UA = "WanbanTV/0.5.0";
    private static final String PROXY_PREFIX = "https://gh-proxy.org/";
    private static final long MAX_INDEX_BYTES = 1024L * 1024L;
    private static final String KEY_ACCELERATOR = "rom_accelerator";

    private static RomLibrary instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final File dir;
    private final File marketDir;
    private final List<IndexRequests> requests = new ArrayList<>();
    private final Map<String,IndexRequests> sourceGates = new LinkedHashMap<>();
    private final File installedFile;
    private final Handler main;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    /** 启用的 FC 源（声明顺序 = 去重优先级：精选在前、全量在后）。 */
    private volatile List<MarketSources.Source> sources = new ArrayList<MarketSources.Source>();
    /** 每个源最近一次提交的解析结果（键 = 源 id）。 */
    private final Map<String, ParsedIndex> parsedBySource = new LinkedHashMap<String, ParsedIndex>();
    /** 每个源的下载上下文（repo / base / proxy），键 = 源 id。 */
    private final Map<String, String[]> ctxBySource = new HashMap<String, String[]>();
    private final Map<String, String> indexTextBySource = new HashMap<String, String>();
    private final Map<String, String> remoteTextBySource = new HashMap<String, String>();
    /** 市场目录：所有启用 FC 源合并去重后的条目（只读快照，整表替换）。 */
    private volatile Map<String, RomEntry> entries = new LinkedHashMap<String, RomEntry>();
    /** 本机已下载的 ROM 记录（与源无关持久化，关闭源后仍可展示 / 启动 / 删除）。 */
    private final Map<String, RomEntry> local = new LinkedHashMap<String, RomEntry>();
    private final Map<String, String> errors = new HashMap<String, String>();
    private final RomDownloader downloader = new RomDownloader();
    private volatile View target;
    private boolean accelerator;
    private final java.util.concurrent.atomic.AtomicInteger dataVersion =
            new java.util.concurrent.atomic.AtomicInteger();

    private static final class ParsedIndex {
        String repo, base, proxy;
        Map<String, RomEntry> entries;
        List<GameMetadata> metas;
    }

    private RomLibrary(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.prefs = this.context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        this.dir = RomStore.dir(this.context.getFilesDir());
        this.marketDir = new File(this.context.getFilesDir(), "market");
        this.installedFile = new File(this.dir.getParentFile(), "installed.json");
        this.main = new Handler(Looper.getMainLooper());
        /* 0.5.2.8 反馈 5：下载代理加速默认「直连」；用户手动切换过则按落盘值优先。 */
        this.accelerator = prefs.getBoolean(KEY_ACCELERATOR, false);
        loadInstalled();
        this.sources = MarketSources.load(this.context).fcSources();
        /* 已下载的 ROM 先注册进注册表：断网 / 关闭 FC 源也留在「我的」可玩（D-058）。 */
        syncRegistry();
        loadSources();
    }

    public int dataVersion() { return dataVersion.get(); }

    public static synchronized RomLibrary load(Context context) {
        if (instance == null) instance = new RomLibrary(context);
        return instance;
    }

    public static RomLibrary get() { return instance; }

    /**
     * C-01：是否 FC 条目（市场目录或本机已下载记录里有的都算）；按 slug 查表，不再看号段。
     */
    public static boolean isFc(String gameId) {
        return instance != null && gameId != null
                && (instance.entries.containsKey(gameId) || instance.local.containsKey(gameId));
    }

    /** 条目查找：市场目录优先，其次本机已下载记录（关闭源后仍能取到文件名 / 名称 / 说明）。 */
    public static RomEntry entry(String gameId) {
        if (instance == null || gameId == null) return null;
        RomEntry e = instance.entries.get(gameId);
        return e != null ? e : instance.local.get(gameId);
    }

    /** Installed input/help follow the actual local content, independently of a newer channel row. */
    public RomEntry runtimeEntry(String id) {
        RomEntry installed = local.get(id);
        return installed != null ? installed : entry(id);
    }

    /** 全部市场 FC 条目 id（合并去重后），按清单顺序。 */
    public String[] ids() {
        return entries.keySet().toArray(new String[0]);
    }

    /** 是否只存在于本机已下载记录（不在当前任何启用源的市场目录里）。 */
    public boolean isLocalOnly(String gameId) {
        return gameId != null && !entries.containsKey(gameId) && local.containsKey(gameId);
    }

    public void setTarget(View view) { this.target = view; }

    int count() { return entries.size(); }

    /** v0.2.5.9: 精选 ROM 的按键说明；不是本库条目的返回空串。 */
    public String controls(String gameId) {
        RomEntry item = entry(gameId);
        return item == null ? "" : item.controls;
    }

    /** v0.2.5.9: 该条目是否人工确认过「方向键 + A 就能玩」。 */
    boolean remotePlayable(String gameId) {
        RomEntry item = entry(gameId);
        return item != null && item.remote;
    }

    boolean accelerator() { return accelerator; }

    /* ---------------- 源加载 / 多源合并 ---------------- */

    /** 后台加载当前启用的全部 FC 源：先各自读缓存，再各自拉远端。 */
    private void loadSources() {
        for (IndexRequests old : requests) old.cancel();
        requests.clear();
        for (MarketSources.Source src : sources) {
            IndexRequests gate = sourceGate(src.id);
            requests.add(gate);
            IndexRequests.Request request = gate.begin(src.id, src.manifest, cacheFile(src));
            pool.execute(() -> {
                String cached = src.isAsset() ? readAsset(src.assetPath()) : readText(request.cache);
                ParsedIndex parsed = parseIndex(cached);
                if (parsed != null) main.post(() -> {
                    if (gate.accepts(request)) commitSource(src, parsed, cached, true);
                });
                if (src.isRemote() && gate.accepts(request)) refreshRemote(src, gate, request, cached);
            });
        }
    }

    /** Refresh enabled FC sources in place; existing catalogs stay visible throughout. */
    public void checkForUpdates() {
        for (MarketSources.Source src : sources) if (!src.devOnly) retrySource(src.id);
    }

    public boolean retrySource(String id) {
        for (MarketSources.Source src : sources) if (src.id.equals(id) && !src.devOnly) {
            IndexRequests gate = sourceGate(src.id); requests.add(gate);
            IndexRequests.Request request = gate.begin(src.id, src.manifest, cacheFile(src));
            pool.execute(() -> {
                if (src.isRemote()) refreshRemote(src,gate,request,readText(request.cache));
                else {
                    String text=readAsset(src.assetPath()); ParsedIndex parsed=parseIndex(text);
                    main.post(() -> {
                        if (!gate.accepts(request)) return;
                        if(parsed!=null)commitSource(src,parsed,text,false);
                        tv.wanban.service.market.MarketRefresh.shared.complete(src.id,src.name,parsed==null?"清单无效":"",
                                parsed==null?java.util.Collections.emptyList():parsed.entries.keySet()); refresh();
                    });
                }
            }); return true;
        }
        return false;
    }

    private IndexRequests sourceGate(String id) {
        IndexRequests gate=sourceGates.get(id);
        if(gate==null){gate=new IndexRequests();sourceGates.put(id,gate);}return gate;
    }

    /**
     * 设置页 / 手机 H5 切换市场源后调用：重新取启用的 FC 源列表，有变化就清空目录、
     * 摘掉不再展示的 FC 注册条目（已下载的保留），再按新源重载。
     */
    public synchronized void syncSources() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::syncSources);
            return;
        }
        List<MarketSources.Source> next = MarketSources.load(this.context).fcSources();
        if (sameSources(next, sources)) return;
        sources = next;
        parsedBySource.clear();
        ctxBySource.clear();
        indexTextBySource.clear();
        remoteTextBySource.clear();
        entries = new LinkedHashMap<String, RomEntry>();
        syncRegistry();
        GameCatalog.invalidate();
        refresh();
        loadSources();
    }

    private static boolean sameSources(List<MarketSources.Source> a, List<MarketSources.Source> b) {
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            MarketSources.Source x = a.get(i);
            MarketSources.Source y = b.get(i);
            if (!x.id.equals(y.id) || !x.manifest.equals(y.manifest)) return false;
        }
        return true;
    }

    private File cacheFile(MarketSources.Source src) {
        return new File(marketDir, src.id + ".json");
    }

    /**
     * 后台线程解析某个 FC 源的清单并预建元数据，不碰注册表与 UI 状态。
     * 坏 JSON 整份拒绝、返回 null（调用方保留旧表）；重复 slug 只认第一条。
     */
    private ParsedIndex parseIndex(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            RomIndex index = RomIndex.parse(text);
            for (String warning : index.warnings) Log.w(TAG, warning);
            ParsedIndex parsed = new ParsedIndex();
            parsed.repo = index.repo; parsed.base = index.base; parsed.proxy = index.proxy;
            parsed.entries = index.entries;
            parsed.metas = new ArrayList<GameMetadata>(index.entries.size());
            for (RomEntry item : index.entries.values()) parsed.metas.add(metadata(item));
            return parsed;
        } catch (Exception error) {
            Log.w(TAG, "ROM index rejected; retaining previous catalog", error);
            return null;
        }
    }

    /** 主线程轻量提交单个源的结果：保存该源解析结果 → 重建合并目录 → 更新注册表。 */
    private void commitSource(MarketSources.Source src, ParsedIndex parsed, String text, boolean fromCache) {
        if (parsed == null || text == null) return;
        if (fromCache) tv.wanban.service.market.MarketRefresh.shared.baseline(src.id, parsed.entries.keySet());
        if (fromCache && remoteTextBySource.containsKey(src.id)) return;
        if (text.equals(indexTextBySource.get(src.id))) return;
        parsedBySource.put(src.id, parsed);
        ctxBySource.put(src.id, new String[]{parsed.repo, parsed.base, parsed.proxy});
        indexTextBySource.put(src.id, text);
        if (!fromCache) remoteTextBySource.put(src.id, text);
        rebuildMerged();
        syncRegistry();
        GameCatalog.invalidate();
        refresh();
    }

    /** 按启用源声明顺序合并：同 id 只留先出现来源的条目（精选优先），成员集合记进 sourceIds。 */
    private void rebuildMerged() {
        Map<String, RomEntry> next = new LinkedHashMap<String, RomEntry>();
        for (MarketSources.Source src : sources) {
            ParsedIndex parsed = parsedBySource.get(src.id);
            if (parsed == null || parsed.entries == null) continue;
            for (RomEntry item : parsed.entries.values()) {
                item.sourceIds.clear();
                RomEntry exist = next.get(item.slug);
                if (exist == null) {
                    item.sourceId = src.id;
                    next.put(item.slug, item);
                } else {
                    exist.sourceIds.add(src.id);
                }
            }
        }
        entries = next;
    }

    /**
     * 把「合并目录 + 本机已下载记录」写进 GameRegistry，并摘掉不再属于任何启用源且没下载过的 FC 条目。
     * 市场页只展示合并目录（entries），「我的」按状态过滤；关闭 FC 源后市场为空，已下载的仍在「我的」。
     */
    private void syncRegistry() {
        GameRegistry registry = GameRegistry.get();
        Map<String, RomEntry> catalog = entries;
        for (RomEntry item : catalog.values()) {
            RomEntry active = local.containsKey(item.slug) ? local.get(item.slug) : item;
            GameMetadata metadata = metadata(active);
            registry.upsert(metadata, RomIndex.runtimeInput(active, metadata));
        }
        for (RomEntry item : local.values()) {
            if (!catalog.containsKey(item.slug)) {
                GameMetadata metadata = metadata(item);
                registry.upsert(metadata, RomIndex.runtimeInput(item, metadata));
            }
        }
        List<GameMetadata> all = registry.all();
        for (GameMetadata meta : all) {
            if (meta == null || meta.id == null) continue;
            if (!GameMetadata.KIND_FC.equals(meta.kind)) continue;
            if (catalog.containsKey(meta.id) || local.containsKey(meta.id)) continue;
            registry.remove(meta.id);
        }
    }

    private static GameMetadata metadata(RomEntry item) {
        boolean remote = item.remote;
        int padButtons = GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM
                | GameMetadata.PAD_SECOND | GameMetadata.PAD_START | GameMetadata.PAD_SELECT;
        java.util.Set<String> turboDefault = java.util.Collections.emptySet();
        java.util.Set<String> turboCore = java.util.Collections.emptySet();
        if (item.input != null) {
            int declared = item.input.padBits();
            if (declared != 0) padButtons = declared;
            turboDefault = item.input.turboDefault();
            turboCore = item.input.turboCore();
        }
        return new GameMetadata(item.slug, GameMetadata.KIND_FC, item.name, item.glyph(),
                GameMetadata.DEV_KEYBOARD | GameMetadata.DEV_GAMEPAD
                        | (remote ? GameMetadata.DEV_REMOTE : 0),
                GameMetadata.LAYOUT_IMMERSIVE,
                /* v0.2.5.9: 遥控器可玩 = 方向键 + A 就能通关，不再要求第二个动作键。 */
                remote ? GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM
                        : GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM
                                | GameMetadata.NEED_SECOND_ACTION,
                NesGameModule.class,
                GameMetadata.pad(padButtons, "A", "B", GameMetadata.SECOND_KEY_B, "START",
                        turboDefault, turboCore),
                item.controls, remote);
    }

    private void refreshRemote(MarketSources.Source src, IndexRequests gate,
                               IndexRequests.Request request, String cached) {
        String url = request.manifest;
        String text = httpGetText(url);
        if (text == null && url.startsWith("https://raw.githubusercontent.com/")) {
            text = httpGetText(PROXY_PREFIX + url);
        }
        if (!gate.accepts(request)) return;
        ParsedIndex parsed = parseIndex(text);
        if (parsed == null) {
            main.post(() -> { if(gate.accepts(request)) {
                tv.wanban.service.market.MarketRefresh.shared.complete(src.id,src.name,"网络或清单不可用",java.util.Collections.emptyList()); refresh();
            }}); return;
        }
        String cacheError = "";
        try {
            if (!gate.save(request, text)) cacheError = "市场缓存保存失败";
        } catch (IOException failure) {
            Log.w(TAG, "FC cache write failed", failure);
            cacheError = "市场缓存保存失败";
        }
        String fresh = text;
        String result = cacheError;
        main.post(() -> {
            if (gate.accepts(request)) {
                commitSource(src, parsed, fresh, false);
                tv.wanban.service.market.MarketRefresh.shared.complete(src.id,src.name,result,parsed.entries.keySet()); refresh();
            }
        });
    }

    /* ---------------- 本机已下载记录（与源解耦） ---------------- */

    private void loadInstalled() {
        String text = readText(installedFile);
        if (text == null || text.trim().isEmpty()) return;
        try {
            JSONObject root = new JSONObject(text);
            JSONArray items = root.optJSONArray("items");
            if (items == null) return;
            for (int i = 0; i < items.length(); i++) {
                JSONObject row = items.optJSONObject(i);
                if (row == null) continue;
                RomEntry item;
                try {
                    item = RomIndex.readEntry(tv.wanban.service.market.MiniJson.parseObject(row.toString()),
                            root.optInt("formatVersion", 1), null, new ArrayList<>());
                } catch (Exception bad) { Log.w(TAG, "ignoring invalid local ROM record", bad); continue; }
                if (item.slug.isEmpty() || item.file == null || item.file.isEmpty()) continue;
                File target = RomStore.target(dir, item.file);
                if (!RomStore.ready(target, item.bytes)) continue;
                local.put(item.slug, item);
            }
        } catch (Exception error) {
            Log.w(TAG, "installed rom record ignored: " + error.getMessage());
        }
    }

    private void rememberLocal(RomEntry item) {
        if (item == null || item.slug.isEmpty() || local.containsKey(item.slug)) return;
        local.put(item.slug, item);
        persistInstalled();
    }

    private void persistInstalled() {
        try {
            java.util.Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("formatVersion", 3);
            java.util.List<Object> rows = new ArrayList<>();
            for (RomEntry item : local.values()) rows.add(RomIndex.snapshot(item));
            snapshot.put("items", rows);
            writeText(installedFile, tv.wanban.service.market.MiniJson.stringify(snapshot));
        } catch (Exception error) {
            Log.w(TAG, "installed rom persist failed: " + error);
        }
    }

    private static String json(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') out.append('\\').append(ch);
            else if (ch == '\n') out.append("\\n");
            else if (ch == '\r') out.append("\\r");
            else out.append(ch);
        }
        return out.toString();
    }

    private String[] contextOf(RomEntry item) {
        if (item == null) return null;
        String[] ctx = ctxBySource.get(item.sourceId);
        if (ctx != null) return ctx;
        for (String[] value : ctxBySource.values()) return value;
        return null;
    }

    private String proxyGate() {
        for (String[] ctx : ctxBySource.values()) {
            if (ctx != null && ctx.length > 2 && ctx[2] != null && !ctx[2].isEmpty()) return ctx[2];
        }
        return "";
    }

    private String readAsset(String path) {
        InputStream in = null;
        try {
            AssetManager assets = context.getAssets();
            in = assets.open(path);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.e(TAG, "fc-rom asset unreadable: " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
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
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(java.util.Locale.US).contains("text/html")) return null;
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
            Log.w(TAG, "fc-rom fetch failed: " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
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
            if (file.exists()) //noinspection ResultOfMethodCallIgnored
                file.delete();
            if (!tmp.renameTo(file)) Log.w(TAG, "cache rename failed");
        } catch (IOException error) {
            Log.w(TAG, "cache write failed: " + error);
        }
    }

    public File file(String gameId) {
        RomEntry item = entry(gameId);
        return item == null ? null : RomStore.target(dir, item.file);
    }

    public int state(String gameId) {
        RomEntry item = entry(gameId);
        if (item == null) return HallCardText.READY;
        if (downloader.isRunning(gameId)) return HallCardText.DOWNLOADING;
        long now = android.os.SystemClock.uptimeMillis();
        boolean ready;
        if (item.readyCheckAt != 0L && now - item.readyCheckAt < 500L) {
            ready = item.readyCached;
        } else {
            File file = RomStore.target(dir, item.file);
            ready = RomStore.ready(file, item.bytes);
            item.readyCached = ready;
            item.readyCheckAt = now;
        }
        if (ready) {
            synchronized (item) {
                if (!item.probed) {
                    item.header = RomStore.probe(RomStore.target(dir, item.file));
                    item.probed = true;
                }
            }
            /* 下载完成即记进本机记录：之后即使关掉 FC 市场源也留在「我的」可玩（D-058）。 */
            if (!local.containsKey(item.slug)) rememberLocal(item);
            return HallCardText.READY;
        }
        return errors.containsKey(gameId) ? HallCardText.FAILED : HallCardText.MISSING;
    }

    public int percent(String gameId) { return downloader.percent(gameId); }

    public String error(String gameId) {
        String text = errors.get(gameId);
        return text == null ? "" : text;
    }

    public boolean downloading() { return downloader.busy(); }

    /** Second line of the card, or "" when the id is not a ROM at all. */
    public String cardText(String gameId) {
        RomEntry item = entry(gameId);
        if (item != null) return HallCardText.online(item, state(gameId), percent(gameId), error(gameId));
        /* v0.4.0.3: 内置 FC 已下线（NesRom.ALL 为空），没有资产内 ROM 可再生成卡片文案。 */
        return "";
    }

    /**
     * true = 可以立即启动；false = 已发起下载（或正在下载 / 失败待重试），界面只刷新卡片。
     */
    public boolean prepare(String gameId) {
        RomEntry item = entry(gameId);
        if (item == null) return true;
        int state = state(gameId);
        if (state == HallCardText.READY) return true;
        if (downloader.isRunning(gameId)) return false;
        start(gameId, item);
        return false;
    }

    private void start(String gameId, RomEntry item) {
        File out = file(gameId);
        if (out == null) return;
        tv.wanban.service.market.ContentTasks.shared.init(context.getFilesDir());
        if (!tv.wanban.service.market.ContentTasks.shared.acquire(gameId,item.sourceId,"rom:"+item.sha256+":"+item.bytes)) return;
        String[] ctx = contextOf(item);
        String repo = ctx == null ? "" : ctx[0];
        String base = ctx == null ? "" : ctx[1];
        String proxy = ctx == null ? "" : ctx[2];
        errors.remove(gameId);
        String primary = item.url(repo, base, proxy, accelerator);
        String fallback = item.url(repo, base, proxy, !accelerator);
        synchronized (item) { item.probed = false; }
        item.readyCheckAt = 0L;
        downloader.start(gameId, primary, fallback, out, item.bytes, item.sha256, watch);
        refresh();
    }

    public boolean cancel(String gameId) {
        tv.wanban.service.market.ContentTasks.Snapshot task=tv.wanban.service.market.ContentTasks.shared.get(gameId);
        if(task!=null&&!task.cancellable())return false;
        if (!downloader.isRunning(gameId)) return false;
        downloader.cancel(gameId);
        errors.remove(gameId);
        refresh();
        return true;
    }

    /**
     * v0.2.5.2: 大厅「移除游戏」。只删本机下载出来的 ROM（含残留 .part）与失败记录，
     * assets 里的预置 ROM 不碰；删完之后 state() 回到 MISSING，市场里那张卡仍是
     * 「未下载」，随时能重新下载，所以不需要额外的隐藏名单。
     * v0.5.4.2：同时从本机已下载记录里删掉（源已关闭时「我的」也不再保留它）。
     */
    public boolean remove(String gameId) {
        RomEntry item = entry(gameId);
        if (item == null) return false;
        if (downloader.isRunning(gameId)) return false;
        errors.remove(gameId);
        synchronized (item) { item.probed = false; }
        item.readyCheckAt = 0L;
        File out = RomStore.target(dir, item.file);
        File part = RomStore.part(out);
        if (part.exists()) part.delete();
        if (out.exists()) out.delete();
        if (local.remove(gameId) != null) persistInstalled();
        if (!entries.containsKey(gameId)) {
            syncRegistry();
            GameCatalog.invalidate();
        }
        refresh();
        tv.wanban.service.market.ContentTasks.shared.forget(gameId);
        return !RomStore.ready(out, item.bytes);
    }

    /** 返回键在大厅会先走这里：只要有下载在飞，就先取消，而不是弹退出确认。 */
    public boolean cancelAll() {
        boolean any = false;
        List<String> ids = new ArrayList<String>(entries.keySet());
        ids.addAll(local.keySet());
        for (String id : ids) {
            if (cancel(id)) any = true;
        }
        return any;
    }

    public String toggleAccelerator() {
        accelerator = !accelerator;
        prefs.edit().putBoolean(KEY_ACCELERATOR, accelerator).apply();
        return acceleratorLine();
    }

    private String acceleratorGate() {
        String proxy = proxyGate();
        return proxy.isEmpty() ? "gh-proxy.org"
                : proxy.replace("https://", "").replace("http://", "");
    }

    /** 供设置页显示用的简短开关文案：开=加速(gateway)、关=直连 */
    public String acceleratorOptionText() {
        String gate = acceleratorGate();
        return accelerator ? "加速(" + gate + ")" : "直连";
    }

    public String acceleratorLine() {
        String gate = acceleratorGate();
        String mode = accelerator ? "加速开（" + gate + "）" : "加速关（raw 直连）";
        return "在线 ROM " + entries.size() + " 款 · " + mode + " · 设置页可切换";
    }

    public String downloadLine() {
        if (!downloader.busy()) return "";
        int active = 0;
        int shown = 0;
        for (Map.Entry<String, RomEntry> row : entries.entrySet()) {
            if (!downloader.isRunning(row.getKey())) continue;
            active++;
            shown = Math.max(shown, downloader.percent(row.getKey()));
        }
        if (active == 0) return "";
        return "下载中 " + active + " 项 · " + shown + "% · 返回键取消";
    }

    private final RomDownloader.Watch watch = new RomDownloader.Watch() {
        @Override public void changed() { refresh(); }

        @Override public void failed(String gameId, String error) {
            if (error != null && !error.isEmpty() && !"已取消".equals(error)) errors.put(gameId, error);
            refresh();
        }
    };

    private void refresh() {
        dataVersion.incrementAndGet();
        View view = target;
        if (view != null) view.postInvalidate();
    }
}
