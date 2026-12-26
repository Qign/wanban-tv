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
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesHeader;

/**
 * A5.1 / A5.2: the white-listed FC library and the state machine behind each card.
 *
 * <p>C-01：条目身份直接用清单里的字符串 slug（如 {@code contra}），不再有数字槽位与
 * {@code 100+} 映射表；行顺序即 {@code fc-rom.json} 的 {@code items[]} 顺序。Nothing here
 * invents a capability: a card is either 未下载 / 下载中 / 就绪 / 失败, and 就绪 is only
 * reported when the file on disk matches the byte count the index promised.
 *
 * <p>清单真源在分发仓库（{@code wanban-apps/fc-rom.json}，地址由
 * {@code assets/market/sources.json} 的 {@code fc-rom} 源声明）：启动先读上一次成功拉取的
 * 缓存（{@code files/market/fc-rom.json}），随后后台再拉一次，成功即原子写缓存并整表替换
 * 条目（与 {@code WebAppLibrary} 同构）。宿主不内置清单副本，断网首启则市场没有 FC 条目。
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
    private final File cacheFile;
    private final MarketSources.Source source;
    private final Handler main;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile Map<String, RomEntry> entries = new LinkedHashMap<String, RomEntry>();
    private final Map<String, String> errors = new HashMap<String, String>();
    private final RomDownloader downloader = new RomDownloader();
    private volatile View target;
    private volatile String repo = "";
    private volatile String base = "";
    private volatile String proxy = "";
    private boolean accelerator;
    private volatile String lastIndexText = "";
    private volatile String lastRemoteText = "";
    private final java.util.concurrent.atomic.AtomicInteger dataVersion =
            new java.util.concurrent.atomic.AtomicInteger();

    private static final class ParsedIndex {
        String repo, base, proxy;
        Map<String, RomEntry> entries;
        java.util.List<GameMetadata> metas;
    }

    private RomLibrary(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.prefs = this.context.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        this.dir = RomStore.dir(this.context.getFilesDir());
        this.cacheFile = new File(new File(this.context.getFilesDir(), "market"), "fc-rom.json");
        this.main = new Handler(Looper.getMainLooper());
        /* 0.5.2.8 反馈 5：下载代理加速默认「直连」；用户手动切换过则按落盘值优先。 */
        this.accelerator = prefs.getBoolean(KEY_ACCELERATOR, false);
        this.source = MarketSources.load(this.context).fcSource();
        if (source == null) return;
        /* 0.5.2.8「先进入，先玩本地的」：fc-rom.json（800+ 条、约 200KB）不在主线程同步解析。
         * 后台读缓存并解析成对象后 post 回主线程轻量提交，随后再拉远端；断网时最多只显示
         * 本地已装小应用与内置离线内容，已下载 ROM 在缓存解析提交后立即出现在「我的」。 */
        pool.execute(new Runnable() {
            @Override public void run() {
                String text = source.isAsset() ? readAsset(source.assetPath()) : readText(cacheFile);
                final String cachedText = text;
                final ParsedIndex parsed = parseIndex(cachedText);
                if (parsed != null) {
                    main.post(new Runnable() {
                        @Override public void run() { commitIndex(parsed, cachedText, true); }
                    });
                }
                if (source.isRemote()) refreshRemote();
            }
        });
    }

    public int dataVersion() { return dataVersion.get(); }

    public static synchronized RomLibrary load(Context context) {
        if (instance == null) instance = new RomLibrary(context);
        return instance;
    }

    public static RomLibrary get() { return instance; }

    /** C-01：是否 fc-rom 源条目（按 slug 查表，不再看号段）。 */
    public static boolean isFc(String gameId) {
        return instance != null && gameId != null && instance.entries.containsKey(gameId);
    }

    public static RomEntry entry(String gameId) {
        return instance == null || gameId == null ? null : instance.entries.get(gameId);
    }

    /** 全部 FC 条目 id，按清单 {@code items[]} 顺序。 */
    public String[] ids() {
        return entries.keySet().toArray(new String[0]);
    }

    public void setTarget(View view) { this.target = view; }

    int count() { return entries.size(); }

    /** v0.2.5.9: 精选 ROM 的按键说明；不是本库条目的返回空串。 */
    public String controls(String gameId) {
        RomEntry item = entries.get(gameId);
        return item == null ? "" : item.controls;
    }

    /** v0.2.5.9: 该条目是否人工确认过「方向键 + A 就能玩」。 */
    boolean remotePlayable(String gameId) {
        RomEntry item = entries.get(gameId);
        return item != null && item.remote;
    }

    boolean accelerator() { return accelerator; }

    /**
     * 后台线程解析 {@code fc-rom.json} 并预建元数据，不碰注册表与 UI 状态。
     * 坏 JSON 整份拒绝、返回 null（调用方保留旧表）；重复 slug 只认第一条。
     */
    private ParsedIndex parseIndex(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        ParsedIndex parsed = new ParsedIndex();
        String nextRepo;
        String nextBase;
        String nextProxy;
        Map<String, RomEntry> next = new LinkedHashMap<String, RomEntry>();
        try {
            JSONObject root = new JSONObject(text);
            nextRepo = root.optString("repo", "");
            nextBase = root.optString("base", "");
            nextProxy = root.optString("proxy", "");
            /* 根级 input 块：通用输入声明（当前用 turbo 默认 / 核心连发键），随分发清单更新。 */
            tv.wanban.sdk.InputSpec rootInput = null;
            org.json.JSONObject inputObj = root.optJSONObject("input");
            if (inputObj != null) {
                java.util.List<String> inputWarnings = new java.util.ArrayList<String>();
                try {
                    Map<String, Object> rawInput = tv.wanban.service.market.MiniJson.parseObject(inputObj.toString());
                    rootInput = tv.wanban.service.market.SourceIndex.buildInput(rawInput, inputWarnings, "");
                } catch (Exception bad) {
                    Log.w(TAG, "fc-rom input block ignored: " + bad.getMessage());
                }
                for (String warning : inputWarnings) Log.w(TAG, "fc-rom input: " + warning);
            }
            JSONArray items = root.optJSONArray("items");
            int total = items == null ? 0 : items.length();
            for (int i = 0; i < total; i++) {
                JSONObject row = items.optJSONObject(i);
                if (row == null) continue;
                /* v0.2.5.9: controls / remote 跟着 fc-rom.json 走，遥控器可玩只在人工确认过的条目上标。 */
                boolean remote = row.optBoolean("remote", false);
                RomEntry item = new RomEntry(row.optString("id", "rom" + i),
                        row.optString("name", ""), row.optString("file", ""),
                        row.optLong("size", 0), row.optString("type", ""), row.optInt("year", 0),
                        row.optString("controls", ""), remote, rootInput);
                /* C-01：身份就是清单 slug，重复 slug 只认第一条。 */
                if (next.containsKey(item.slug)) continue;
                next.put(item.slug, item);
            }
        } catch (Exception error) {
            Log.e(TAG, "fc-rom.json rejected: " + error);
            return null;
        }
        parsed.repo = nextRepo;
        parsed.base = nextBase;
        parsed.proxy = nextProxy;
        parsed.entries = next;
        parsed.metas = new ArrayList<GameMetadata>(next.size());
        for (RomEntry item : next.values()) parsed.metas.add(metadata(item));
        return parsed;
    }

    /** 主线程轻量提交：替换 volatile 表引用 + O(1) upsert，856 条约几毫秒完成。 */
    private void commitIndex(ParsedIndex parsed, String text, boolean fromCache) {
        if (parsed == null || text == null) return;
        if (fromCache && !lastRemoteText.isEmpty()) return;
        if (text.equals(lastIndexText)) return;
        repo = parsed.repo;
        base = parsed.base;
        proxy = parsed.proxy;
        entries = parsed.entries;
        GameRegistry registry = GameRegistry.get();
        for (GameMetadata meta : parsed.metas) registry.upsert(meta, null);
        GameCatalog.invalidate();
        lastIndexText = text;
        if (!fromCache) lastRemoteText = text;
        refresh();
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

    private void refreshRemote() {
        if (source == null || !source.isRemote()) return;
        final String url = source.manifest;
        pool.execute(new Runnable() {
            @Override public void run() {
                String text = httpGetText(url);
                if (text == null && url.startsWith("https://raw.githubusercontent.com/")) {
                    /* 与 ROM 下载同一口径：raw 不通时走加速网关再试一次。 */
                    text = httpGetText(PROXY_PREFIX + url);
                }
                if (text == null || text.equals(lastIndexText)) return;
                final ParsedIndex parsed = parseIndex(text);
                if (parsed == null) return;
                writeText(cacheFile, text);
                final String fresh = text;
                main.post(new Runnable() {
                    @Override public void run() { commitIndex(parsed, fresh, false); }
                });
            }
        });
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
        RomEntry item = entries.get(gameId);
        return item == null ? null : RomStore.target(dir, item.file);
    }

    public int state(String gameId) {
        RomEntry item = entries.get(gameId);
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
        RomEntry item = entries.get(gameId);
        if (item != null) return HallCardText.online(item, state(gameId), percent(gameId), error(gameId));
        /* v0.4.0.3: 内置 FC 已下线（NesRom.ALL 为空），没有资产内 ROM 可再生成卡片文案。 */
        return "";
    }

    /**
     * true = 可以立即启动；false = 已发起下载（或正在下载 / 失败待重试），界面只刷新卡片。
     */
    public boolean prepare(String gameId) {
        RomEntry item = entries.get(gameId);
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
        errors.remove(gameId);
        String primary = item.url(repo, base, proxy, accelerator);
        String fallback = item.url(repo, base, proxy, !accelerator);
        synchronized (item) { item.probed = false; }
        item.readyCheckAt = 0L;
        downloader.start(gameId, primary, fallback, out, item.bytes, watch);
        refresh();
    }

    public boolean cancel(String gameId) {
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
     */
    public boolean remove(String gameId) {
        RomEntry item = entries.get(gameId);
        if (item == null) return false;
        if (downloader.isRunning(gameId)) downloader.cancel(gameId);
        errors.remove(gameId);
        synchronized (item) { item.probed = false; }
        item.readyCheckAt = 0L;
        File out = file(gameId);
        if (out != null) {
            File part = RomStore.part(out);
            if (part.exists()) part.delete();
            if (out.exists()) out.delete();
        }
        refresh();
        return state(gameId) == HallCardText.MISSING;
    }

    /** 返回键在大厅会先走这里：只要有下载在飞，就先取消，而不是弹退出确认。 */
    public boolean cancelAll() {
        boolean any = false;
        for (String id : new ArrayList<String>(entries.keySet())) {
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
        return proxy == null || proxy.isEmpty() ? "gh-proxy.org"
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
