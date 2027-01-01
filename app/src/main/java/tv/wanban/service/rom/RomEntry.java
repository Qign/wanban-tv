package tv.wanban.service.rom;
import tv.wanban.service.nes.NesHeader;

/**
 * A5.1: one row of {@code fc-rom.json}（分发仓库在线拉取的 FC 白名单，C-01）.
 *
 * <p>The list is deliberately small (45 rows against 856 files in the upstream repo):
 * every row here has a name, a type, a year and an expected byte count, which is what
 * lets the hall label a card before anything is downloaded.
 */
public final class RomEntry {
    public final String slug;
    public final String name;
    final String file;
    final String type;
    public final long bytes;
    final int year;
    public int releaseYear() { return year; }
    /** v0.2.5.9: 精选 ROM 的操作说明，取自 index.json 的 controls；没写就是空串。 */
    public final String controls;
    public final tv.wanban.service.market.ContentInfo content;
    public final String inputJson, sha256;
    /** v0.2.5.9: 人工确认过「方向键 + A 就能通关」的才为 true（index.json 的 remote）。 */
    public final boolean remote;
    /** fc-rom.json 根级 input 声明（turbo 等通用输入约定）；没写为 null。 */
    public final tv.wanban.sdk.InputSpec input;
    /** v0.5.4.2 多源合并：去重后条目的主源 id（声明顺序靠前的启用源优先，如 fc-rom1 精选在前）。 */
    public String sourceId = "";
    /** v0.5.4.2 多源合并：所有收录该 id 的启用源 id（精选 + 全量同时开启时两个都有），供市场按源筛选。 */
    public final java.util.List<String> sourceIds = new java.util.ArrayList<String>();

    /** Filled lazily once the file is on disk. */
    public NesHeader header = NesHeader.NONE;
    boolean probed;
    /** 0.5.2.8：磁盘 ready 状态短时缓存（500ms），避免每帧对每个可见 ROM 做文件系统 stat。 */
    volatile long readyCheckAt;
    volatile boolean readyCached;

    /** v0.2.5.9: 老调用点保持 6 参，说明留空、不标遥控器可玩。 */
    public RomEntry(String slug, String name, String file, long bytes, String type, int year) {
        this(slug, name, file, bytes, type, year, "", false);
    }

    public RomEntry(String slug, String name, String file, long bytes, String type, int year,
             String controls, boolean remote) {
        this(slug, name, file, bytes, type, year, controls, remote, null);
    }

    public RomEntry(String slug, String name, String file, long bytes, String type, int year,
             String controls, boolean remote, tv.wanban.sdk.InputSpec input) {
        this(slug, name, file, bytes, type, year, controls, remote, input,
                legacyInfo(type, controls), "", "");
    }

    public RomEntry(String slug, String name, String file, long bytes, String type, int year,
             String controls, boolean remote, tv.wanban.sdk.InputSpec input,
             tv.wanban.service.market.ContentInfo content, String inputJson, String sha256) {
        this.content = content; this.inputJson = inputJson; this.sha256 = sha256;
        this.input = input;
        this.slug = slug == null || slug.isEmpty() ? "rom" : slug;
        this.name = name == null || name.isEmpty() ? this.slug : name;
        this.file = file == null ? "" : file;
        this.bytes = bytes;
        this.type = type == null ? "" : type;
        this.year = year;
        this.controls = controls == null ? "" : controls.trim();
        this.remote = remote;
    }

    private static tv.wanban.service.market.ContentInfo legacyInfo(String type, String controls) {
        java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("type", "game"); row.put("kind", "EMU"); row.put("platform", "nes");
        row.put("category", tv.wanban.service.market.ContentInfo.legacyCategory(type));
        row.put("instructions", controls);
        return new tv.wanban.service.market.ContentInfo(row, null);
    }

    /** 条目分类（fc-rom.json 的 type，如 ACT / STG）；v2 市场按它中文映射分节（§14.10）。 */
    public String type() { return type; }

    /** "ACT · 1988" — type + year, the part that needs no file at all. */
    public String label() {
        StringBuilder out = new StringBuilder();
        if (!content.category.isEmpty()) out.append(content.categoryLabel());
        if (year > 0) {
            if (out.length() > 0) out.append(" · ");
            out.append(year);
        }
        return out.length() == 0 ? name : out.toString();
    }

    /** One or two characters for the card icon slot. */
    String glyph() {
        if (name.isEmpty()) return "游";
        return name.length() <= 2 ? name : name.substring(0, 1);
    }

    /** Accelerated URL first; the plain raw URL is only used when the flag is off. */
    public String url(String repo, String base, String proxy, boolean useProxy) {
        String root = repo == null ? "" : repo.trim();
        if (!root.isEmpty() && !root.endsWith("/")) root = root + "/";
        String prefix = base == null ? "" : base.trim();
        while (prefix.startsWith("/")) prefix = prefix.substring(1);
        if (!prefix.isEmpty() && !prefix.endsWith("/")) prefix = prefix + "/";
        String raw = root + prefix + encode(file);
        String gate = proxy == null ? "" : proxy.trim();
        if (!useProxy || gate.isEmpty()) return raw;
        if (!gate.endsWith("/")) gate = gate + "/";
        return gate + raw;
    }

    /** Percent-encodes UTF-8 bytes so Chinese file names survive the URL path. */
    static String encode(String path) {
        if (path == null || path.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char ch = path.charAt(i);
            boolean safe = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.'
                    || ch == '~' || ch == '/';
            if (safe) { out.append(ch); continue; }
            byte[] bytes;
            try {
                bytes = String.valueOf(ch).getBytes("UTF-8");
            } catch (java.io.UnsupportedEncodingException error) {
                bytes = new byte[] {(byte) '?'};
            }
            for (byte value : bytes) {
                out.append('%');
                int high = (value >> 4) & 0x0f;
                int low = value & 0x0f;
                out.append(Character.toUpperCase(Character.forDigit(high, 16)));
                out.append(Character.toUpperCase(Character.forDigit(low, 16)));
            }
        }
        return out.toString();
    }
}
