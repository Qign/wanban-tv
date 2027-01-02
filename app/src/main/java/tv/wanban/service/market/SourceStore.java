package tv.wanban.service.market;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.music.MusicPresets;

/**
 * 自定义市场源 / 直播源存储（D-061 / FR-64 / FR-65，开放生态）。
 *
 * <p>内置源来自 {@code assets/market/sources.json} 与 {@code LiveProbeConfig.DEFAULT_SOURCE}；
 * 用户通过 TV 设置页「源管理」或手机 H5 添加的源保存在 {@code wanban_sources} 偏好里。
 * 宿主不背书来源，只存地址与启停 / 默认状态，校验交给 {@link SourceRules}。
 */
public final class SourceStore {
    private static final String TAG = "WanbanSources";
    private static final String PREFS = "wanban_sources";
    private static final String KEY_ITEMS = "items";
    private static final String KEY_DEFAULT_MARKET = "default_market";
    private static final String KEY_DEFAULT_LIVE = "default_live";
    private static final String KEY_MUSIC_SEEDED = "music_seeded";
    /** v0.5.5.3：旧版把 16 条直链逐条落盘，升级后归集成两条合集并置位。 */
    private static final String KEY_MUSIC_GROUPED = "music_grouped";
    /** v0.5.5.5：内置音乐源收敛为「中文电台书架」一条（撤掉电台直链 / 中文播客 RSS 两条合集）。 */
    private static final String KEY_MUSIC_SHELVES = "music_shelves_v2";

    /** v0.5.5.1 曾逐条内置过的 16 条直链 / RSS（仅迁移清理旧落盘用，v0.5.5.5 起不再内置）。 */
    private static final String[] LEGACY_MUSIC_URLS = {
            "http://listen.mrg.fm:8060/stream",
            "https://stream.ella-radio.de/ella-smooth-lounge/mp3-192/?ref=radio-browser",
            "http://jazz.radioskymusic.com:7006/live",
            "http://stream.radioparadise.com/mellow-192",
            "http://ice6.somafm.com/sonicuniverse-256-mp3",
            "https://coderadio-admin-v2.freecodecamp.org/listen/coderadio/radio.mp3",
            "https://streamssleu.chilltrax.com/stream",
            "https://phoebe.streamerr.co:4140/ambient.mp3",
            "https://wfmt.streamguys1.com/main-source",
            "https://14103.live.streamtheworld.com/KUSCAAC96.aac",
            "https://yitianshijie.net/feed/audio.xml",
            "https://busangpodcast.com/feed/audio.xml",
            "https://buzaichang.xyz/feed/audio.xml",
            "https://avocadotoast.typlog.io/feed/audio.xml",
            "http://podcast.weareones.com/feed.xml",
            "https://sspai.typlog.io/feed/audio.xml",
    };

    public static final String BUILTIN_APPS = "wanban-apps";
    public static final String BUILTIN_FC = "fc-rom";
    public static final String BUILTIN_LIVE = "builtin-live";

    /** 源列表项（内置源与自定义源统一视图）。 */
    public static final class Entry {
        public final String id;
        public final String type;
        public final String name;
        public final String url;
        public final boolean builtin;
        public final boolean enabled;
        public final boolean isDefault;
        public final boolean closable;
        public final boolean deletable;

        Entry(String id, String type, String name, String url, boolean builtin,
                boolean enabled, boolean isDefault) {
            this.id = id == null ? "" : id;
            this.type = type == null ? SourceRules.TYPE_MARKET : type;
            this.name = name == null ? "" : name;
            this.url = url == null ? "" : url;
            this.builtin = builtin;
            this.enabled = enabled;
            this.isDefault = isDefault;
            this.deletable = !builtin;
            this.closable = builtin ? !BUILTIN_APPS.equals(this.id) : true;
        }
    }

    /** 增删改结果。 */
    public static final class Result {
        public final boolean ok;
        public final String message;
        public final Entry entry;

        Result(boolean ok, String message, Entry entry) {
            this.ok = ok;
            this.message = message == null ? "" : message;
            this.entry = entry;
        }
    }

    private static final class Custom {
        String id, type, name, url;
        boolean enabled;
    }

    private static SourceStore instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final List<Custom> custom = new ArrayList<Custom>();
    /** v0.5.4.2：内置源启停覆盖（id → 有效状态）——内置源可在 sources.json 里默认关（如 FC 全量），也要能再打开。 */
    private final Map<String, Boolean> builtinOverrides = new HashMap<String, Boolean>();
    private String defaultMarket = "";
    private String defaultLive = "";

    private SourceStore(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.defaultMarket = prefs.getString(KEY_DEFAULT_MARKET, "");
        this.defaultLive = prefs.getString(KEY_DEFAULT_LIVE, "");
        parseItems(prefs.getString(KEY_ITEMS, ""));
        /*
         * v0.5.5.1：首次启动写入已实测的公开直链验证清单，用户可随时关闭 / 删除。
         * v0.5.5.3：直链 / 播客 RSS 归集为两条合集源（电台直链 / 中文播客 RSS）；
         * 已落盘旧版 16 条单体预设的安装迁移一次（只清预设，保留用户自加源）。
         */
        if (!prefs.getBoolean(KEY_MUSIC_SEEDED, false)) {
            seedMusicBundles();
            prefs.edit().putBoolean(KEY_MUSIC_SEEDED, true)
                    .putBoolean(KEY_MUSIC_GROUPED, true).apply();
            persist();
        } else if (!prefs.getBoolean(KEY_MUSIC_GROUPED, false)) {
            Set<String> legacyIds = new HashSet<String>();
            for (String url : LEGACY_MUSIC_URLS) {
                legacyIds.add(SourceRules.idFor(SourceRules.TYPE_MUSIC, url));
            }
            for (int i = custom.size() - 1; i >= 0; i--) {
                Custom c = custom.get(i);
                if (SourceRules.TYPE_MUSIC.equals(c.type) && legacyIds.contains(c.id)) custom.remove(i);
            }
            seedMusicBundles();
            prefs.edit().putBoolean(KEY_MUSIC_GROUPED, true).apply();
            persist();
        }
        /*
         * v0.5.5.5：内置音乐源收敛为一条「中文电台书架」（播客书架 index.json，1 源 10 歌单）。
         * 撤掉旧的「电台直链」(wanban-preset://radio) 与「中文播客 RSS」(wanban-preset://podcast)
         * 两条内置占位源；用户自己添加的 RSS / m3u / 直链保持不动。
         */
        if (!prefs.getBoolean(KEY_MUSIC_SHELVES, false)) {
            for (int i = custom.size() - 1; i >= 0; i--) {
                Custom c = custom.get(i);
                if (!SourceRules.TYPE_MUSIC.equals(c.type)) continue;
                if (c.url != null && c.url.startsWith("wanban-preset://") && !MusicPresets.isPreset(c.url)) {
                    custom.remove(i);
                }
            }
            seedMusicBundles();
            prefs.edit().putBoolean(KEY_MUSIC_SHELVES, true).apply();
            persist();
        }
    }

    /** 写入内置音乐源（当前只有「中文电台书架」；已存在同 id 则跳过）。 */
    private void seedMusicBundles() {
        for (MusicPresets.Bundle b : MusicPresets.bundles()) {
            boolean exists = false;
            for (Custom c : custom) {
                if (b.id.equals(c.id)) { exists = true; break; }
            }
            if (exists) continue;
            Custom c = new Custom();
            c.id = b.id;
            c.type = SourceRules.TYPE_MUSIC;
            c.name = b.name;
            c.url = b.uri;
            c.enabled = true;
            custom.add(c);
        }
    }

    public static synchronized SourceStore get(Context context) {
        if (instance == null && context != null) instance = new SourceStore(context);
        return instance;
    }

    private void parseItems(String json) {
        custom.clear();
        builtinOverrides.clear();
        if (json == null || json.trim().isEmpty()) return;
        try {
            Map<String, Object> root = MiniJson.parseObject("{\"items\":" + json + "}");
            List<Object> rows = MiniJson.list(root, "items");
            if (rows == null) return;
            for (Object raw : rows) {
                if (!(raw instanceof Map)) continue;
                @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
                Custom c = new Custom();
                c.id = MiniJson.str(row, "id", "");
                c.type = MiniJson.str(row, "type", SourceRules.TYPE_MARKET);
                c.name = MiniJson.str(row, "name", "");
                c.url = MiniJson.str(row, "url", "");
                c.enabled = MiniJson.bool(row, "enabled", true);
                boolean builtin = MiniJson.bool(row, "builtin", false);
                if (c.id.isEmpty()) continue;
                if (builtin) {
                    builtinOverrides.put(c.id, Boolean.valueOf(c.enabled));
                } else if (!c.name.isEmpty() && !c.url.isEmpty()) {
                    custom.add(c);
                }
            }
        } catch (Exception error) {
            Log.e(TAG, "items unreadable: " + error);
        }
    }

    private void persist() {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Custom c : custom) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"id\":\"").append(escape(c.id))
                    .append("\",\"type\":\"").append(escape(c.type))
                    .append("\",\"name\":\"").append(escape(c.name))
                    .append("\",\"url\":\"").append(escape(c.url))
                    .append("\",\"enabled\":").append(c.enabled).append('}');
        }
        for (Map.Entry<String, Boolean> row : builtinOverrides.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"id\":\"").append(escape(row.getKey()))
                    .append("\",\"type\":\"market\",\"builtin\":true,\"enabled\":")
                    .append(row.getValue().booleanValue()).append('}');
        }
        sb.append(']');
        prefs.edit().putString(KEY_ITEMS, sb.toString()).apply();
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else sb.append(c);
        }
        return sb.toString();
    }

    /* ---------------- 查询 ---------------- */

    /** 不带默认标记的原始列表。 */
    private List<Entry> collectRaw(String type) {
        List<Entry> out = new ArrayList<Entry>();
        if (SourceRules.TYPE_LIVE.equals(type)) {
            Boolean liveOverride = builtinOverrides.get(BUILTIN_LIVE);
            out.add(new Entry(BUILTIN_LIVE, type, "内置直播源", tv.wanban.service.live.LiveProbeConfig.DEFAULT_SOURCE,
                    true, liveOverride == null || liveOverride.booleanValue(), false));
        } else if (SourceRules.TYPE_MARKET.equals(type)) {
            /* 市场内置源只属于市场源；音乐源（TYPE_MUSIC）只列用户可编辑的直链 / RSS 清单。 */
            for (MarketSources.Source s : MarketSources.builtinSources(context).all()) {
                Boolean override = builtinOverrides.get(s.id);
                boolean enabled = override != null ? override.booleanValue() : s.enabled;
                out.add(new Entry(s.id, type, s.name, s.manifest, true, enabled, false));
            }
        }
        for (Custom c : custom) {
            if (!type.equals(c.type)) continue;
            String name = MusicPresets.ID_SHELVES.equals(c.id) && MusicPresets.isPreset(c.url)
                    && "中文电台书架".equals(c.name) ? MusicPresets.NAME_SHELVES : c.name;
            out.add(new Entry(c.id, type, name, c.url, false, c.enabled, false));
        }
        return out;
    }

    /** 实际生效的默认源 id（结果列表里 isDefault=true 的那一项）。 */
    private String resolveDefault(String type, List<Entry> raw) {
        String want = SourceRules.TYPE_LIVE.equals(type) ? defaultLive : defaultMarket;
        for (Entry e : raw) {
            if (e.enabled && e.id.equals(want)) return e.id;
        }
        String builtinId = SourceRules.TYPE_LIVE.equals(type) ? BUILTIN_LIVE : BUILTIN_APPS;
        for (Entry e : raw) {
            if (e.enabled && e.id.equals(builtinId)) return e.id;
        }
        for (Entry e : raw) {
            if (e.enabled) return e.id;
        }
        return "";
    }

    public List<Entry> list(String type) {
        List<Entry> raw = collectRaw(type);
        String def = resolveDefault(type, raw);
        List<Entry> out = new ArrayList<Entry>(raw.size());
        for (Entry e : raw) {
            out.add(e.id.equals(def)
                    ? new Entry(e.id, e.type, e.name, e.url, e.builtin, e.enabled, true) : e);
        }
        return out;
    }

    public Entry byId(String type, String id) {
        for (Entry e : list(type)) if (e.id.equals(id)) return e;
        return null;
    }

    public int enabledCount(String type) {
        int n = 0;
        for (Entry e : list(type)) if (e.enabled) n++;
        return n;
    }

    /* ---------------- 校验与变更 ---------------- */

    public SourceRules.Result validate(String type, String name, String url) {
        List<String> urls = new ArrayList<String>();
        List<String> names = new ArrayList<String>();
        for (Entry e : collectRaw(type)) {
            urls.add(e.url);
            names.add(e.name);
        }
        return SourceRules.validate(type, name, url, urls, names);
    }

    public synchronized Result add(String type, String name, String url) {
        SourceRules.Result check = validate(type, name, url);
        if (!check.ok) return new Result(false, check.message, null);
        Custom c = new Custom();
        String base = SourceRules.idFor(type, url.trim());
        String id = base;
        int n = 2;
        while (idExists(type, id)) id = base + "-" + (n++);
        c.id = id;
        c.type = SourceRules.normalizeType(type);
        c.name = name.trim();
        c.url = url.trim();
        c.enabled = true;
        custom.add(c);
        persist();
        changed();
        Entry entry = null;
        for (Entry e : list(type)) if (e.id.equals(c.id)) entry = e;
        return new Result(true, "已添加源「" + c.name + "」", entry);
    }

    private boolean idExists(String type, String id) {
        for (Entry e : collectRaw(type)) if (e.id.equals(id)) return true;
        return false;
    }

    public synchronized Result toggle(String type, String id) {
        Entry entry = byId(type, id);
        if (entry == null) return new Result(false, "源不存在", null);
        if (!entry.closable) return new Result(false, "内置默认源不可关闭", entry);
        if (entry.builtin) {
            builtinOverrides.put(id, Boolean.valueOf(!entry.enabled));
        } else {
            for (Custom c : custom) {
                if (c.id.equals(id)) { c.enabled = !c.enabled; break; }
            }
        }
        if (!byId(type, id).enabled) clearDefaultIf(type, id);
        persist();
        changed();
        Entry next = byId(type, id);
        return new Result(true, (next != null && next.enabled ? "已开启「" : "已关闭「")
                + entry.name + "」", next);
    }

    public synchronized Result remove(String type, String id) {
        Entry entry = byId(type, id);
        if (entry == null) return new Result(false, "源不存在", null);
        if (!entry.deletable) return new Result(false, "内置源不可删除", entry);
        for (int i = custom.size() - 1; i >= 0; i--) {
            if (custom.get(i).id.equals(id)) custom.remove(i);
        }
        clearDefaultIf(type, id);
        persist();
        changed();
        return new Result(true, "已删除「" + entry.name + "」", entry);
    }

    public synchronized Result setDefault(String type, String id) {
        Entry entry = byId(type, id);
        if (entry == null) return new Result(false, "源不存在", null);
        if (!entry.enabled) {
            /* 直播源单选：设为默认即启用并切为唯一生效源；市场源仍要求先开启。 */
            if (!SourceRules.isLive(type)) return new Result(false, "请先开启该源", entry);
            if (entry.builtin) builtinOverrides.put(id, Boolean.TRUE);
            else {
                for (Custom c : custom) {
                    if (c.id.equals(id)) { c.enabled = true; break; }
                }
            }
            persist();
        }
        if (SourceRules.TYPE_LIVE.equals(type)) defaultLive = id;
        else defaultMarket = id;
        prefs.edit().putString(SourceRules.TYPE_LIVE.equals(type) ? KEY_DEFAULT_LIVE : KEY_DEFAULT_MARKET, id).apply();
        changed();
        return new Result(true, "已将「" + entry.name + "」设为默认", byId(type, id));
    }

    /**
     * 源行主键动作：
     * <ul>
     *   <li>直播源（单选，仅默认源生效）：点非默认行 → 设为默认（已停用则一并启用）；
     *       点默认行 → 停用（不可关闭时不变）。</li>
     *   <li>市场源（多源合并）：停用 → 启用 → 设为默认 三态切换。</li>
     * </ul>
     */
    public synchronized Result activateRow(String type, String id) {
        Entry entry = byId(type, id);
        if (entry == null) return new Result(false, "源不存在", null);
        if (SourceRules.isLive(type)) {
            if (!entry.isDefault) return setDefault(type, id);
            if (entry.closable) return toggle(type, id);
            return new Result(true, "「" + entry.name + "」已是默认源且不可关闭", entry);
        }
        if (!entry.enabled) return toggle(type, id);
        if (!entry.isDefault) return setDefault(type, id);
        if (entry.closable) return toggle(type, id);
        return new Result(true, "「" + entry.name + "」已是默认源且不可关闭", entry);
    }

    private void clearDefaultIf(String type, String id) {
        if (SourceRules.TYPE_LIVE.equals(type)) {
            if (id.equals(defaultLive)) {
                defaultLive = "";
                prefs.edit().remove(KEY_DEFAULT_LIVE).apply();
            }
        } else {
            if (id.equals(defaultMarket)) {
                defaultMarket = "";
                prefs.edit().remove(KEY_DEFAULT_MARKET).apply();
            }
        }
    }

    /** 市场源变更后刷新市场源注册表缓存并让 AppLibrary 改用新的默认源。 */
    private void changed() {
        // 手机端变更只在主线程通知市场库，避免跨线程改动注册表。
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(this::changed);
            return;
        }
        MarketSources.invalidate();
        try {
            AppLibrary library = AppLibrary.get();
            if (library != null) library.syncDefaultSource();
        } catch (RuntimeException error) {
            Log.w(TAG, "app library sync skipped: " + error);
        }
        try {
            tv.wanban.service.rom.RomLibrary rom = tv.wanban.service.rom.RomLibrary.get();
            if (rom != null) rom.syncSources();
        } catch (RuntimeException error) {
            Log.w(TAG, "rom library sync skipped: " + error);
        }
    }

    /* ---------------- 直播源读取 ---------------- */

    /** 当前生效的自定义默认直播源地址（直播源单选，不叠加）；默认仍是内置源时返回空串。 */
    public String customLiveDefaultUrl() {
        for (Entry e : list(SourceRules.TYPE_LIVE)) {
            if (e.isDefault && !e.builtin) return e.url;
        }
        return "";
    }

    /** 内置直播源是否开启；关闭且不回落自定义默认源时直播页不再加载内置清单。 */
    public boolean liveBuiltinEnabled() {
        for (Entry e : list(SourceRules.TYPE_LIVE)) {
            if (BUILTIN_LIVE.equals(e.id)) return e.enabled;
        }
        return true;
    }

    /** 当前是否有启用的直播源。 */
    public boolean hasEnabledLive() {
        for (Entry e : list(SourceRules.TYPE_LIVE)) if (e.enabled) return true;
        return false;
    }

    /** 重置进程内缓存（单测 / 调试用）。 */
    public static synchronized void reset() {
        instance = null;
    }

    /** 供 SourceHub 构造结果时的简单键值辅助。 */
    static Map<String, String> mapOf(String... kv) {
        Map<String, String> m = new HashMap<String, String>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
