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
 * names the manifest (bundled asset or remote https {@code index.json}) and the id slot
 * range it owns, so the source's entries can be addressed without collisions.
 */
public final class MarketSources {
    public static final String SCHEMA_FC = "fc-rom-v1";
    public static final String SCHEMA_APPS = "wanban-v2";

    private static final String TAG = "WanbanMarket";
    private static final String ASSET_PATH = "market/sources.json";

    public static final class Source {
        public final String id;
        public final String name;
        public final String schema;
        public final String manifest;
        public final int slotMin;
        public final int slotMax;
        public final boolean isDefault;
        public final boolean enabled;
        public final boolean devOnly;

        Source(String id, String name, String schema, String manifest, int slotMin, int slotMax,
               boolean isDefault, boolean enabled, boolean devOnly) {
            this.id = id;
            this.name = name;
            this.schema = schema;
            this.manifest = manifest;
            this.slotMin = slotMin;
            this.slotMax = slotMax;
            this.isDefault = isDefault;
            this.enabled = enabled;
            this.devOnly = devOnly;
        }

        public boolean isAppSource() { return SCHEMA_APPS.equals(schema); }

        public boolean isFcSource() { return SCHEMA_FC.equals(schema); }

        /** {@code asset:<path under assets/>} vs remote https URL. */
        public boolean isAsset() { return manifest.startsWith("asset:"); }

        public String assetPath() {
            return isAsset() ? manifest.substring("asset:".length()) : "";
        }

        public boolean isRemote() { return manifest.startsWith("https://"); }

        public boolean owns(int slot) { return slot >= slotMin && slot <= slotMax; }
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
        for (Source source : sources) if (source.isAppSource() && source.enabled) return source;
        return null;
    }

    public Source fcSource() {
        for (Source source : sources) if (source.isFcSource() && source.enabled) return source;
        return null;
    }

    public Source defaultSource() {
        for (Source source : sources) if (source.enabled && source.isDefault) return source;
        for (Source source : sources) if (source.enabled) return source;
        return null;
    }

    /** Reads the bundled registry; never throws (an absent/corrupt file yields an empty list). */
    public static MarketSources load(Context context) {
        try {
            InputStream in = context.getAssets().open(ASSET_PATH);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int got;
                while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
                return parse(new String(out.toByteArray(), StandardCharsets.UTF_8), new ArrayList<String>());
            } finally {
                in.close();
            }
        } catch (Exception error) {
            Log.e(TAG, "sources.json unreadable: " + error);
            return new MarketSources(new ArrayList<Source>());
        }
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
            List<Object> range = MiniJson.list(row, "slotRange");
            if (id.isEmpty() || name.isEmpty() || manifest.isEmpty() || range == null || range.size() != 2
                    || !(range.get(0) instanceof Number) || !(range.get(1) instanceof Number)
                    || !(SCHEMA_FC.equals(schema) || SCHEMA_APPS.equals(schema))
                    || !(manifest.startsWith("asset:") || manifest.startsWith("https://"))) {
                warnings.add("source row skipped: " + id);
                continue;
            }
            int min = ((Number) range.get(0)).intValue();
            int max = ((Number) range.get(1)).intValue();
            if (min < 0 || max < min || max > 999) {
                warnings.add("source range invalid: " + id);
                continue;
            }
            boolean overlap = false;
            for (Source other : out) {
                if (min <= other.slotMax && max >= other.slotMin) { overlap = true; break; }
            }
            if (overlap) {
                warnings.add("source range overlaps: " + id);
                continue;
            }
            out.add(new Source(id, name, schema, manifest, min, max,
                    MiniJson.bool(row, "default", false),
                    MiniJson.bool(row, "enabled", true),
                    MiniJson.bool(row, "devOnly", false)));
        }
        return new MarketSources(out);
    }
}
