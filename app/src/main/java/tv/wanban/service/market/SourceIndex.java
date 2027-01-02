package tv.wanban.service.market;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import tv.wanban.sdk.BackPolicy;
import tv.wanban.sdk.InputSpec;

/**
 * C-01 §三: the source format v2 reader, shared by the remote channel index
 * ({@code index.json}), the bundled fallback snapshot and the manifest inside a
 * {@code .wba} package.
 *
 * <pre>
 * { "version": 2, "repo": "https://…/main/", "base": "apps/", "proxy": "https://gh-proxy.org/",
 *   "items": [ { id, name, desc, type, tags, kind, version, apiVersion, entry, icon,
 *                capabilities, input, backPolicy, file, size, sha256 } ] }
 * </pre>
 *
 * <p>The envelope is shared with the FC ROM source (v1); only the item fields differ.
 * Unknown keys are ignored; a malformed item is skipped with a warning instead of
 * discarding the whole list, except in {@link #parsePackageItem} where one bad item is
 * the whole package.
 */
public final class SourceIndex {
    public static final int VERSION_FC = 1;
    public static final int VERSION_APPS = 2;
    public static final int HOST_SDK_VERSION = 1;

    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z][a-z0-9-]*(\\.[a-z0-9][a-z0-9-]*)+$");
    private static final Pattern ENTRY_PATTERN =
            Pattern.compile("^[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)+$");
    private static final Pattern VERSION_PATTERN = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");
    private static final Pattern SHA_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    public static final class Item {
        public final String sourceId;
        public final String id;
        public final String name;
        public final String desc;
        public final ContentInfo content;
        public final String type;
        public final List<String> tags;
        public final String kind;
        public final String version;
        public final int apiVersion;
        public final String entry;
        public final String icon;
        /** 可选封面/背景图路径或 https URL（0.5.2.7 新增；相对路径相对源根目录 repo）。 */
        public final String cover;
        /** 解析后的图片下载地址（加速地址优先）与直连回退；空串表示无图。 */
        public final String iconUrl, iconUrlFallback, coverUrl, coverUrlFallback;
        public final ScreenshotSet screenshots;
        public final String publisher;
        public final List<String> capabilities;
        public final InputSpec input;
        public final String backPolicy;
        public final String layout;
        /** Channel index only: path relative to {@code base}; null for a package manifest. */
        public final String file;
        public final long size;
        public final String sha256;
        /** Resolved download URL (accelerated first) and its direct fallback. */
        public final String url;
        public final String urlFallback;

        Item(String sourceId, String id, String name, String desc, String type, List<String> tags,
             String kind, String version, int apiVersion, String entry, String icon, String publisher,
             List<String> capabilities, InputSpec input, String backPolicy, String layout,
             String file, long size, String sha256, String url, String urlFallback) {
            this(sourceId, id, name, desc, type, tags, kind, version, apiVersion, entry, icon, publisher,
                    capabilities, input, backPolicy, layout, file, size, sha256, url, urlFallback,
                    "", icon != null && icon.startsWith("https://") ? icon : "",
                    icon != null && icon.startsWith("https://") ? icon : "", "", "");
        }

        Item(String sourceId, String id, String name, String desc, String type, List<String> tags,
             String kind, String version, int apiVersion, String entry, String icon, String publisher,
             List<String> capabilities, InputSpec input, String backPolicy, String layout,
             String file, long size, String sha256, String url, String urlFallback,
             String cover, String iconUrl, String iconUrlFallback, String coverUrl, String coverUrlFallback) {
            this(sourceId, id, name, desc, type, tags, kind, version, apiVersion, entry, icon, publisher,
                    capabilities, input, backPolicy, layout, file, size, sha256, url, urlFallback,
                    cover, iconUrl, iconUrlFallback, coverUrl, coverUrlFallback, null);
        }

        Item(String sourceId, String id, String name, String desc, String type, List<String> tags,
             String kind, String version, int apiVersion, String entry, String icon, String publisher,
             List<String> capabilities, InputSpec input, String backPolicy, String layout,
             String file, long size, String sha256, String url, String urlFallback,
             String cover, String iconUrl, String iconUrlFallback, String coverUrl, String coverUrlFallback,
             ContentInfo content) {
            this(sourceId, id, name, desc, type, tags, kind, version, apiVersion, entry, icon, publisher,
                    capabilities, input, backPolicy, layout, file, size, sha256, url, urlFallback,
                    cover, iconUrl, iconUrlFallback, coverUrl, coverUrlFallback, content, ScreenshotSet.EMPTY);
        }

        Item(String sourceId, String id, String name, String desc, String type, List<String> tags,
             String kind, String version, int apiVersion, String entry, String icon, String publisher,
             List<String> capabilities, InputSpec input, String backPolicy, String layout,
             String file, long size, String sha256, String url, String urlFallback,
             String cover, String iconUrl, String iconUrlFallback, String coverUrl, String coverUrlFallback,
             ContentInfo content, ScreenshotSet screenshots) {
            this.screenshots = screenshots;
            this.content = content == null ? ContentInfo.EMPTY : content;
            this.sourceId = sourceId == null ? "" : sourceId;
            this.id = id;
            this.name = name;
            this.desc = desc == null ? "" : desc;
            this.type = type;
            this.tags = Collections.unmodifiableList(tags);
            this.kind = kind;
            this.version = version;
            this.apiVersion = apiVersion;
            this.entry = entry == null ? "" : entry;
            this.icon = icon == null ? "" : icon;
            this.cover = cover == null ? "" : cover;
            this.iconUrl = iconUrl == null ? "" : iconUrl;
            this.iconUrlFallback = iconUrlFallback == null ? this.iconUrl : iconUrlFallback;
            this.coverUrl = coverUrl == null ? "" : coverUrl;
            this.coverUrlFallback = coverUrlFallback == null ? this.coverUrl : coverUrlFallback;
            this.publisher = publisher == null ? "" : publisher;
            this.capabilities = Collections.unmodifiableList(capabilities);
            this.input = input;
            this.backPolicy = backPolicy;
            this.layout = layout;
            this.file = file;
            this.size = size;
            this.sha256 = sha256 == null ? "" : sha256;
            this.url = url == null ? "" : url;
            this.urlFallback = urlFallback == null ? url : urlFallback;
        }

        public boolean immersive() { return "immersive".equals(layout); }

        public boolean hasCapability(String name) { return capabilities.contains(name); }

        /** Card subtitle before installation: type / size / version, matching the hall tone. */
        public String label() {
            return content.categoryLabel() + " · v" + version;
        }
    }

    public final int version;
    public final String sourceId;
    public final String repo;
    public final String base;
    public final String proxy;
    public final List<Item> items;
    public final List<String> warnings;

    private SourceIndex(int version, String sourceId, String repo, String base, String proxy,
                        List<Item> items, List<String> warnings) {
        this.version = version;
        this.sourceId = sourceId;
        this.repo = repo;
        this.base = base;
        this.proxy = proxy;
        this.items = Collections.unmodifiableList(items);
        this.warnings = Collections.unmodifiableList(warnings);
    }

    /** C-01 §4.2: namespaced canonical id ({@code tv.wanban.maze}, {@code github.x.y}). */
    public static boolean validId(String id) {
        return id != null && id.length() <= 64 && ID_PATTERN.matcher(id).matches();
    }

    public static boolean validEntry(String entry) {
        return entry != null && entry.length() <= 200 && ENTRY_PATTERN.matcher(entry).matches();
    }

    /** Parses a channel/fallback source index; {@code version} must be 2. */
    public static SourceIndex parseSource(String json, String sourceId) throws MiniJson.ParseException {
        Map<String, Object> root = MiniJson.parseObject(json);
        int version = MiniJson.integer(root, "version", 0);
        if (!(root.get("version") instanceof Number) || ((Number) root.get("version")).doubleValue() != VERSION_APPS) {
            throw new MiniJson.ParseException("source version must be " + VERSION_APPS + ", got " + version);
        }
        String repo = MiniJson.str(root, "repo", "");
        String base = MiniJson.str(root, "base", "");
        String proxy = MiniJson.str(root, "proxy", "");
        List<String> warnings = new ArrayList<String>();
        List<Item> items = new ArrayList<Item>();
        List<Object> rows = MiniJson.list(root, "items");
        if (rows == null) throw new MiniJson.ParseException("source items must be an array");
        for (Object raw : rows) {
            if (!(raw instanceof Map)) { warnings.add("item skipped: not an object"); continue; }
            @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
            try {
                items.add(parseItem(row, sourceId, repo, base, proxy, true, warnings));
            } catch (MiniJson.ParseException bad) {
                warnings.add("item skipped: " + bad.getMessage());
            }
        }
        if (!rows.isEmpty() && items.isEmpty()) {
            throw new MiniJson.ParseException("no valid items: " + warnings.get(0));
        }
        return new SourceIndex(version, sourceId, repo, base, proxy, items, warnings);
    }

    /** Parses the single-item manifest embedded at the root of a {@code .wba} package. */
    public static Item parsePackageItem(String json) throws MiniJson.ParseException {
        Map<String, Object> root = MiniJson.parseObject(json);
        int version = MiniJson.integer(root, "version", 0);
        if (!(root.get("version") instanceof Number) || ((Number) root.get("version")).doubleValue() != VERSION_APPS) {
            throw new MiniJson.ParseException("package manifest version must be " + VERSION_APPS);
        }
        List<Object> rows = MiniJson.list(root, "items");
        if (rows == null || rows.size() != 1 || !(rows.get(0) instanceof Map)) {
            throw new MiniJson.ParseException("package manifest must hold exactly one item");
        }
        @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) rows.get(0);
        return parseItem(row, "", "", "", "", false, new ArrayList<String>());
    }

    private static Item parseItem(Map<String, Object> row, String sourceId, String repo, String base,
                                  String proxy, boolean requireFile, List<String> warnings)
            throws MiniJson.ParseException {
        String id = MiniJson.str(row, "id", "");
        if (!validId(id)) throw new MiniJson.ParseException("bad-id: " + id);
        String name = MiniJson.str(row, "name", "");
        if (name.isEmpty()) throw new MiniJson.ParseException("missing name: " + id);
        String type = MiniJson.str(row, "type", "");
        if (!"game".equals(type) && !"app".equals(type)) throw new MiniJson.ParseException("bad type: " + id);
        String kind = MiniJson.str(row, "kind", "");
        if (kind.isEmpty()) throw new MiniJson.ParseException("missing kind: " + id);
        String version = MiniJson.str(row, "version", "");
        if (!VERSION_PATTERN.matcher(version).matches()) throw new MiniJson.ParseException("bad version: " + id);
        String entry = MiniJson.str(row, "entry", "");
        if ("DEX".equals(kind) && !validEntry(entry)) throw new MiniJson.ParseException("bad entry: " + id);
        int apiVersion = MiniJson.integer(row, "apiVersion", 1);
        if (apiVersion < 1) throw new MiniJson.ParseException("bad apiVersion: " + id);

        List<String> capabilities = MiniJson.strings(MiniJson.list(row, "capabilities"));
        ContentInfo content = new ContentInfo(row, warnings);
        List<String> tags = content.tags;
        InputSpec input = buildInput(MiniJson.obj(row, "input"), warnings);
        String backPolicy = BackPolicy.parse(MiniJson.str(row, "backPolicy", "")).value;
        String layout = "immersive".equals(MiniJson.str(row, "layout", "")) ? "immersive" : "centered";

        String file = null;
        long size = 0;
        String sha256 = "";
        if (requireFile) {
            file = MiniJson.str(row, "file", "");
            size = MiniJson.number(row, "size", 0);
            sha256 = MiniJson.str(row, "sha256", "");
            if (!safeRelative(file)) throw new MiniJson.ParseException("bad file path: " + id);
            if (size <= 0) throw new MiniJson.ParseException("bad size: " + id);
            if (!SHA_PATTERN.matcher(sha256).matches()) throw new MiniJson.ParseException("bad sha256: " + id);
            if (!repo.startsWith("https://")) throw new MiniJson.ParseException("source repo must be https");
        }
        String raw = requireFile ? join(repo, base, file) : "";
        String url = raw;
        String urlFallback = raw;
        if (requireFile && proxy.startsWith("https://")) {
            String gate = proxy.endsWith("/") ? proxy : proxy + "/";
            url = gate + raw;
        }
        String iconPath = MiniJson.str(row, "icon", "").trim();
        String coverPath = MiniJson.str(row, "cover", "").trim();
        String[] iconUrls = imageUrls(iconPath, repo, proxy, requireFile);
        String[] coverUrls = imageUrls(coverPath, repo, proxy, requireFile);
        return new Item(sourceId, id, name, MiniJson.str(row, "desc", ""), type, tags, kind, version,
                apiVersion, entry, iconPath, MiniJson.str(row, "publisher", ""),
                capabilities, input, backPolicy, layout, file, size, sha256, url, urlFallback,
                coverPath, iconUrls[0], iconUrls[1], coverUrls[0], coverUrls[1], content,
                ScreenshotSet.parse(row.get("screenshots"), repo, proxy, requireFile, warnings));
    }

    /**
     * 图片字段解析：支持 {@code https://} 绝对地址，或相对源根目录 {@code repo} 的安全相对路径
     * （如 {@code icons/xx.png}、{@code covers/xx.png}）。非法或缺失时返回空 URL，不影响条目本身。
     */
    static String[] imageUrls(String path, String repo, String proxy, boolean requireFile) {
        String direct = null;
        if (path != null && path.startsWith("https://")) {
            direct = path;
        } else if (requireFile && safeRelative(path) && repo != null && repo.startsWith("https://")) {
            direct = join(repo, "", path);
        }
        if (direct == null) return new String[]{"", ""};
        String primary = direct;
        if (proxy != null && proxy.startsWith("https://")) {
            String gate = proxy.endsWith("/") ? proxy : proxy + "/";
            primary = gate + direct;
        }
        return new String[]{primary, direct};
    }

    /** {@code repo + base + encode(file)}; {@code repo} keeps its trailing slash. */
    public static String join(String repo, String base, String file) {
        String root = repo == null ? "" : repo.trim();
        if (!root.isEmpty() && !root.endsWith("/")) root = root + "/";
        String prefix = base == null ? "" : base.trim();
        while (prefix.startsWith("/")) prefix = prefix.substring(1);
        if (!prefix.isEmpty() && !prefix.endsWith("/")) prefix = prefix + "/";
        return root + prefix + encodePath(file == null ? "" : file);
    }

    public static boolean safeRelative(String path) {
        if (path == null || path.isEmpty() || path.length() > 200) return false;
        if (path.startsWith("/") || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0) return false;
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) return false;
        }
        return true;
    }

    /** Percent-encodes UTF-8 bytes so Chinese file names survive the URL path. */
    static String encodePath(String path) {
        if (path == null || path.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char ch = path.charAt(i);
            boolean safe = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.' || ch == '~'
                    || ch == '/';
            if (safe) { out.append(ch); continue; }
            byte[] bytes = String.valueOf(ch).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (byte b : bytes) {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)));
                out.append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
        }
        return out.toString();
    }

    /** Parses the {@code input} declaration block (shared with webapps.json installer). */
    public static InputSpec buildInput(Map<String, Object> raw, List<String> warnings) {
        return buildInput(raw, warnings, InputSpec.HALL);
    }

    /** Same as {@link #buildInput(Map, List)} but binds the declaration to a concrete game id. */
    public static InputSpec buildInput(Map<String, Object> raw, List<String> warnings, String gameId) {
        if (raw == null) return null;
        try {
            InputSpec.Builder builder = InputSpec.builder(gameId == null ? InputSpec.HALL : gameId);
            List<String> actions = MiniJson.strings(MiniJson.list(raw, "actions"));
            if (!actions.isEmpty()) builder.actions(actions.toArray(new String[0]));
            Map<String, Object> labels = MiniJson.obj(raw, "labels");
            if (labels != null) {
                for (Map.Entry<String, Object> row : labels.entrySet()) {
                    if (row.getValue() instanceof String) builder.label(row.getKey(), (String) row.getValue());
                }
            }
            List<String> repeat = MiniJson.strings(MiniJson.list(raw, "repeat"));
            if (!repeat.isEmpty()) builder.repeat(repeat.toArray(new String[0]));
            Map<String, Object> pointer = MiniJson.obj(raw, "pointer");
            if (pointer != null) {
                String mode = MiniJson.str(pointer, "mode", InputSpec.MODE_NONE);
                String click = MiniJson.str(pointer, "click", "");
                String drag = MiniJson.str(pointer, "drag", "");
                if (click.isEmpty() && drag.isEmpty()) builder.pointer(mode);
                else builder.pointer(mode, click, drag);
            }
            String pad = MiniJson.str(raw, "pad", "");
            if (!pad.isEmpty()) builder.pad(pad);
            if (raw.containsKey("buttons")) {
                List<String> buttons = MiniJson.strings(MiniJson.list(raw, "buttons"));
                builder.buttons(buttons.toArray(new String[0]));
            }
            /* 通用连发声明：默认连发键 / 由核心按帧翻转的连发键；宿主不再识别具体游戏类型。 */
            Map<String, Object> turbo = MiniJson.obj(raw, "turbo");
            if (turbo != null) {
                builder.turboDefault(MiniJson.strings(MiniJson.list(turbo, "default")).toArray(new String[0]));
                builder.turboCore(MiniJson.strings(MiniJson.list(turbo, "core")).toArray(new String[0]));
            }
            Map<String, Object> keymap = MiniJson.obj(raw, "keymap");
            if (keymap != null) {
                for (Map.Entry<String, Object> row : keymap.entrySet()) {
                    if (row.getValue() instanceof List) {
                        List<String> codes = MiniJson.strings(castList(row.getValue()));
                        if (!codes.isEmpty()) builder.keymap(row.getKey(), codes.toArray(new String[0]));
                    }
                }
            }
            Map<String, Object> web = MiniJson.obj(raw, "web");
            if (web != null) {
                builder.web(MiniJson.str(web, "profile", ""),
                        MiniJson.strings(MiniJson.list(web, "confirmKeys")).toArray(new String[0]));
            }
            Map<String, Object> rawBlock = MiniJson.obj(raw, "raw");
            if (rawBlock != null) {
                builder.raw(MiniJson.str(rawBlock, "profile", ""),
                        MiniJson.strings(MiniJson.list(rawBlock, "codes")).toArray(new String[0]));
            }
            if (raw.containsKey("analog")) builder.analog(MiniJson.bool(raw, "analog", false));
            String secondaryKey = MiniJson.str(raw, "secondaryKey", "");
            if (!secondaryKey.isEmpty()) builder.secondaryKey(secondaryKey);
            return builder.build();
        } catch (RuntimeException error) {
            warnings.add("input block ignored: " + error.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> castList(Object value) {
        return (List<Object>) value;
    }
}
