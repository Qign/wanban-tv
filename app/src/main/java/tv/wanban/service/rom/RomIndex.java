package tv.wanban.service.rom;

import java.util.*;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.ContentInfo;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceIndex;

/** FC v1 adapter and unified v3 reader. Unsupported emulators never enter the NES runtime. */
public final class RomIndex {
    public final String repo, base, proxy;
    public final LinkedHashMap<String, RomEntry> entries = new LinkedHashMap<>();
    public final List<String> warnings = new ArrayList<>();

    private RomIndex(Map<String, Object> root) {
        repo = MiniJson.str(root, "repo", "");
        base = MiniJson.str(root, "base", "");
        proxy = MiniJson.str(root, "proxy", "");
    }

    public static RomIndex parse(String json) throws MiniJson.ParseException {
        Map<String, Object> root = MiniJson.parseObject(json);
        Object format = root.get("version");
        if (!(format instanceof Number) || (((Number) format).doubleValue() != 1
                && ((Number) format).doubleValue() != 3)) throw new MiniJson.ParseException("unsupported ROM index version");
        int version = ((Number) format).intValue();
        RomIndex out = new RomIndex(root);
        if (!out.repo.startsWith("https://")) throw new MiniJson.ParseException("ROM repo must be https");
        List<Object> rows = MiniJson.list(root, "items");
        if (rows == null) throw new MiniJson.ParseException("ROM items must be an array");
        for (Object value : rows) {
            if (!(value instanceof Map)) { out.warnings.add("ignored non-object ROM"); continue; }
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) value;
            try {
                RomEntry entry = readEntry(row, version, MiniJson.obj(root, "input"), out.warnings);
                if (!out.entries.containsKey(entry.slug)) out.entries.put(entry.slug, entry);
            } catch (MiniJson.ParseException bad) { out.warnings.add(bad.getMessage()); }
        }
        if (!rows.isEmpty() && out.entries.isEmpty()) throw new MiniJson.ParseException("no supported ROM entries: " + out.warnings);
        return out;
    }

    public static RomEntry readEntry(Map<String, Object> raw, int format, Map<String, Object> defaults,
                                     List<String> warnings) throws MiniJson.ParseException {
        String id = MiniJson.str(raw, "id", ""), name = MiniJson.str(raw, "name", "");
        String file = MiniJson.str(raw, "file", "");
        long size = MiniJson.number(raw, "size", 0);
        if (id.isEmpty() || name.trim().isEmpty() || !SourceIndex.safeRelative(file) || size <= 0
                || !(raw.get("size") instanceof Number) || ((Number) raw.get("size")).doubleValue() != (double) size)
            throw new MiniJson.ParseException("invalid ROM identity/file/size: " + id);
        Map<String, Object> row = new LinkedHashMap<>(raw);
        if (format == 1) {
            row.put("type", "game"); row.put("kind", "EMU"); row.put("platform", "nes");
            row.put("category", ContentInfo.legacyCategory(MiniJson.str(raw, "type", "")));
            row.put("instructions", MiniJson.str(raw, "controls", ""));
        } else if (!"game".equals(row.get("type")) || !"EMU".equals(row.get("kind"))
                || !"nes".equals(row.get("platform")) || !SourceIndex.validId(id) || !id.startsWith("fc.")) {
            throw new MiniJson.ParseException("unsupported ROM platform or kind: " + id);
        }
        ContentInfo content = new ContentInfo(row, warnings);
        Map<String, Object> input = raw.containsKey("input") ? MiniJson.obj(raw, "input") : defaults;
        InputSpec spec = SourceIndex.buildInput(input, warnings, id);
        String hash = MiniJson.str(raw, "sha256", "");
        if (!hash.isEmpty() && !hash.matches("[0-9a-fA-F]{64}"))
            throw new MiniJson.ParseException("invalid ROM checksum: " + id);
        return new RomEntry(id, name, file, size, content.category, MiniJson.integer(raw, "year", 0),
                content.instructions, MiniJson.bool(raw, "remote", false), spec, content,
                input == null ? "" : MiniJson.stringify(input), hash);
    }

    public static Map<String, Object> snapshot(RomEntry item) throws MiniJson.ParseException {
        Map<String, Object> row = item.content.toMap();
        row.put("id", item.slug); row.put("name", item.name); row.put("file", item.file); row.put("size", item.bytes);
        if (item.year > 0) row.put("year", item.year);
        if (item.remote) row.put("remote", true);
        if (!item.inputJson.isEmpty()) row.put("input", MiniJson.parseObject(item.inputJson));
        if (!item.sha256.isEmpty()) row.put("sha256", item.sha256);
        return row;
    }

    /** Legacy sources commonly declare turbo only; retain the emulator's actual default controls. */
    public static InputSpec runtimeInput(RomEntry item, tv.wanban.sdk.GameMetadata metadata) {
        return item.input == null || item.input.actions().isEmpty() ? InputSpec.fromMetadata(metadata) : item.input;
    }
}
