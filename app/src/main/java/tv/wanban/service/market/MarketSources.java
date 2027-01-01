package tv.wanban.service.market;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * C-01 §5.2: built-in registry of trusted market sources ({@code assets/market/sources.json}).
 *
 * <p>The hall only ever reads sources listed here; a user can never type a URL. Each entry
 * names the manifest (bundled asset or remote https {@code index.json}) and the schema that
 * tells the parser how to read it. C-01：条目身份是清单内的字符串 id，不再分配槽位区间
 * （{@code slotRange} 已删除）。
 */
public final class MarketSources {
    public static final String SCHEMA_FC = "fc-rom-v1";
    public static final String SCHEMA_FC_V3 = "fc-rom-v3";
    public static final String SCHEMA_APPS = "wanban-v2";
    public static final String SCHEMA_WEB = "webapps-v2";

    private static final String TAG = "WanbanMarket";
    private static final String ASSET_PATH = "market/sources.json";

    /**
     * 自定义源页签（v2.1 / 规范 §14.12）：{@code tabs[].label / split / games}。
     * 字段由清单协议 C-01 定义：{@code split} 可缺省（空串 = 平铺），{@code games} 可缺省。
     */
    public static final class Tab {
        public final String label;
        /** 分栏参数，空 = 平铺不显示节标题。 */
        public final String split;
        /** 指定游戏顺序；「全部」页签不配（忽略）。 */
        public final String[] games;

        public Tab(String label, String split, String[] games) {
            this.label = label == null ? "" : label;
            this.split = split == null ? "" : split;
            this.games = games == null ? new String[0] : games;
        }
    }

    public static final class Source {
        public final String id;
        public final String name;
        public final String schema;
        public final String manifest;
        public final boolean isDefault;
        public final boolean enabled;
        public final boolean devOnly;
        /** 源声明的页签；null = 未声明（不出页签行）。 */
        public final Tab[] tabs;

        Source(String id, String name, String schema, String manifest,
               boolean isDefault, boolean enabled, boolean devOnly, Tab[] tabs) {
            this.id = id;
            this.name = name;
            this.schema = schema;
            this.manifest = manifest;
            this.isDefault = isDefault;
            this.enabled = enabled;
            this.devOnly = devOnly;
            this.tabs = tabs;
        }

        public boolean hasTabs() { return tabs != null && tabs.length > 0; }

        public boolean isAppSource() { return SCHEMA_APPS.equals(schema); }
        public boolean isWebSource() { return SCHEMA_WEB.equals(schema); }

        public boolean isFcSource() { return SCHEMA_FC.equals(schema) || SCHEMA_FC_V3.equals(schema); }

        /** {@code asset:<path under assets/>} vs remote https URL. */
        public boolean isAsset() { return manifest.startsWith("asset:"); }

        public String assetPath() {
            return isAsset() ? manifest.substring("asset:".length()) : "";
        }

        public boolean isRemote() { return manifest.startsWith("https://"); }
    }

    private final List<Source> sources;

    private MarketSources(List<Source> sources) {
        this.sources = Collections.unmodifiableList(sources);
    }

    public List<Source> all() { return sources; }

    public Source byId(String id) {
        for (Source source : sources) if (source.id.equals(id)) return source;
        return null;
    }

    public Source appSource() {
        for (Source source : sources) {
            if (source.isAppSource() && source.enabled && source.isDefault) return source;
        }
        for (Source source : sources) if (source.isAppSource() && source.enabled) return source;
        return null;
    }

    public Source fcSource() {
        for (Source source : sources) {
            if (source.isFcSource() && source.enabled && source.isDefault) return source;
        }
        for (Source source : sources) if (source.isFcSource() && source.enabled) return source;
        return null;
    }

    /**
     * v0.5.4.2：全部启用的 FC 市场源（声明顺序 = 优先级：精选在前、全量在后），供 RomLibrary 多源合并。
     * 同一 id 的条目只保留首个来源，其余来源只把 id 记进该条目的成员集合，供市场按源筛选。
     */
    public java.util.List<Source> fcSources() {
        java.util.List<Source> out = new java.util.ArrayList<Source>();
        for (Source source : sources) {
            if (source.isFcSource() && source.enabled) out.add(source);
        }
        return out;
    }

    public Source defaultSource() {
        for (Source source : sources) if (source.enabled && source.isDefault) return source;
        for (Source source : sources) if (source.enabled) return source;
        return null;
    }

    private static MarketSources cached;
    /** 资产内的内置源（不合并用户自定义源），供 {@link SourceStore} 与 {@link #load} 共用。 */
    private static MarketSources builtin;

    /** 只读 assets/market/sources.json 的内置源清单（不合并自定义源，不会与 SourceStore 递归）。 */
    public static synchronized MarketSources builtinSources(Context context) {
        if (builtin != null) return builtin;
        try {
            InputStream in = context.getAssets().open(ASSET_PATH);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int got;
                while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
                builtin = parse(new String(out.toByteArray(), StandardCharsets.UTF_8), new ArrayList<String>());
            } finally {
                in.close();
            }
        } catch (Exception error) {
            Log.e(TAG, "sources.json unreadable: " + error);
            builtin = new MarketSources(new ArrayList<Source>());
        }
        return builtin;
    }

    /** 自定义源变更后丢弃合并缓存，下次 {@link #load} 重新合并。 */
    public static synchronized void invalidate() {
        cached = null;
    }

    /**
     * Reads the bundled registry merged with user custom market sources (D-061); never throws
     * (an absent/corrupt file yields an empty list).
     */
    public static synchronized MarketSources load(Context context) {
        if (cached != null) return cached;
        MarketSources base = builtinSources(context);
        SourceStore store = null;
        try {
            store = context == null ? null : SourceStore.get(context);
        } catch (RuntimeException error) {
            Log.w(TAG, "source store unavailable: " + error);
        }
        if (store == null) {
            cached = base;
            return cached;
        }
        try {
            List<Source> out = new ArrayList<Source>();
            for (SourceStore.Entry e : store.list(SourceRules.TYPE_MARKET)) {
                Source s = base.byId(e.id);
                if (s != null) {
                    out.add(new Source(s.id, s.name, s.schema, s.manifest,
                            e.isDefault, e.enabled, s.devOnly, s.tabs));
                } else {
                    out.add(new Source(e.id, e.name, SCHEMA_APPS, e.url,
                            e.isDefault, e.enabled, false, null));
                }
            }
            cached = new MarketSources(out);
        } catch (RuntimeException error) {
            Log.w(TAG, "source merge failed: " + error);
            cached = base;
        }
        return cached;
    }

    /**
     * Parses the registry; invalid rows are dropped (and reported through {@code warnings})
     * instead of taking the whole marketplace down.
     */
    public static MarketSources parse(String json, List<String> warnings) throws MiniJson.ParseException {
        Map<String, Object> root = MiniJson.parseObject(json);
        if (MiniJson.integer(root, "schemaVersion", 0) != 1) {
            throw new MiniJson.ParseException("sources schemaVersion must be 1");
        }
        List<Source> out = new ArrayList<Source>();
        List<Object> rows = MiniJson.list(root, "sources");
        if (rows == null) return new MarketSources(out);
        for (Object raw : rows) {
            if (!(raw instanceof Map)) continue;
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
            String id = MiniJson.str(row, "id", "");
            String name = MiniJson.str(row, "name", "");
            String schema = MiniJson.str(row, "schema", "");
            String manifest = MiniJson.str(row, "manifest", "");
            if (id.isEmpty() || name.isEmpty() || manifest.isEmpty()
                    || !(SCHEMA_FC.equals(schema) || SCHEMA_FC_V3.equals(schema) || SCHEMA_APPS.equals(schema) || SCHEMA_WEB.equals(schema))
                    || !(manifest.startsWith("asset:") || manifest.startsWith("https://"))) {
                warnings.add("source row skipped: " + id);
                continue;
            }
            boolean duplicate = false;
            for (Source other : out) {
                if (other.id.equals(id)) { duplicate = true; break; }
            }
            if (duplicate) {
                warnings.add("duplicate source id: " + id);
                continue;
            }
            out.add(new Source(id, name, schema, manifest,
                    MiniJson.bool(row, "default", false),
                    MiniJson.bool(row, "enabled", true),
                    MiniJson.bool(row, "devOnly", false),
                    parseTabs(row, id, warnings)));
        }
        return new MarketSources(out);
    }

    /**
     * 读取源行的 {@code tabs}（§14.12）：每项 {label, split?, games?}。
     * 无 tabs / 空数组 / 全部无效 → null（按未声明处理，不出页签行）。
     */
    private static Tab[] parseTabs(Map<String, Object> row, String sourceId, List<String> warnings) {
        List<Object> raw = MiniJson.list(row, "tabs");
        if (raw == null || raw.isEmpty()) return null;
        List<Tab> tabs = new ArrayList<Tab>();
        for (Object item : raw) {
            if (!(item instanceof Map)) continue;
            @SuppressWarnings("unchecked") Map<String, Object> entry = (Map<String, Object>) item;
            String label = MiniJson.str(entry, "label", "").trim();
            if (label.isEmpty()) {
                warnings.add("tab without label skipped: " + sourceId);
                continue;
            }
            boolean duplicate = false;
            for (Tab other : tabs) {
                if (other.label.equals(label)) { duplicate = true; break; }
            }
            if (duplicate) continue;
            String split = MiniJson.str(entry, "split", "").trim();
            List<String> games = MiniJson.strings(MiniJson.list(entry, "games"));
            tabs.add(new Tab(label, split, games.toArray(new String[0])));
        }
        if (tabs.isEmpty()) return null;
        return tabs.toArray(new Tab[0]);
    }
}
