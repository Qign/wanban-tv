package tv.wanban.service.market;

import java.util.*;

/** Shared optional presentation metadata. Never changes input routing or content identity. */
public final class ContentInfo {
    public final String desc, instructions, releaseNotes, type, kind, platform, category, version;
    public final List<String> tags;
    public static final ContentInfo EMPTY = new ContentInfo(Collections.emptyMap(), null);
    public static final String[] GAME_CATEGORIES = {
            "action", "shooter", "fighting", "adventure", "rpg", "strategy", "puzzle",
            "casual", "racing", "sports", "board-card", "rhythm", "simulation", "collection"};
    public static final String[] APP_CATEGORIES = {"tool", "media", "reading", "education",
            "information", "lifestyle", "collection"};
    private static final String[] GAME_LABELS = {"动作", "射击", "格斗", "冒险", "角色扮演", "策略",
            "益智", "休闲", "竞速", "体育", "棋牌", "音乐节奏", "模拟经营", "合集"};
    private static final String[] APP_LABELS = {"工具", "影音", "阅读", "教育", "信息", "生活", "合集"};

    public ContentInfo(Map<String, Object> row, List<String> warnings) {
        desc = text(row, "desc", warnings);
        instructions = text(row, "instructions", warnings);
        releaseNotes = text(row, "releaseNotes", warnings);
        type = text(row, "type", warnings);
        kind = text(row, "kind", warnings);
        platform = text(row, "platform", warnings);
        category = text(row, "category", warnings);
        version = text(row, "version", warnings);
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        Object raw = row.get("tags");
        if (raw instanceof List) {
            for (Object value : (List<?>) raw) {
                if (value instanceof String && !((String) value).trim().isEmpty()) unique.add(((String) value).trim());
                else if (!(value instanceof String) && warnings != null) warnings.add("ignored non-string tag");
            }
        } else if (raw != null && warnings != null) warnings.add("ignored invalid tags");
        tags = Collections.unmodifiableList(new ArrayList<>(unique));
    }

    private static String text(Map<String, Object> row, String key, List<String> warnings) {
        Object value = row.get(key);
        if (value instanceof String) return ((String) value).trim();
        if (value != null && warnings != null) warnings.add("ignored invalid " + key);
        return "";
    }

    public static String legacyCategory(String code) {
        switch (code == null ? "" : code.trim().toUpperCase(Locale.US)) {
            case "ACT": return "action"; case "STG": return "shooter";
            case "PUZ": return "puzzle"; case "RAC": return "racing";
            case "RPG": case "ARPG": return "rpg"; case "FTG": return "fighting";
            case "SPT": return "sports"; case "TAB": return "board-card"; default: return "";
        }
    }

    public static String categoryLabel(String type, String category) {
        String[] codes = "app".equals(type) ? APP_CATEGORIES : GAME_CATEGORIES;
        String[] labels = "app".equals(type) ? APP_LABELS : GAME_LABELS;
        for (int i = 0; i < codes.length; i++) if (codes[i].equals(category)) return labels[i];
        return "未分类";
    }

    public String categoryLabel() { return categoryLabel(type, category); }

    public String platformLabel() {
        switch (platform) {
            case "nes": return "FC/NES"; case "snes": return "SFC/SNES";
            case "gb": return "GB"; case "gbc": return "GBC"; case "gba": return "GBA";
            case "md": return "MD"; default: return platform;
        }
    }

    public Map<String, Object> toMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        put(out, "desc", desc); put(out, "instructions", instructions); put(out, "releaseNotes", releaseNotes);
        put(out, "type", type); put(out, "kind", kind); put(out, "platform", platform);
        put(out, "category", category); put(out, "version", version);
        if (!tags.isEmpty()) out.put("tags", tags);
        return out;
    }
    private static void put(Map<String, Object> out, String key, String value) {
        if (!value.isEmpty()) out.put(key, value);
    }
}
