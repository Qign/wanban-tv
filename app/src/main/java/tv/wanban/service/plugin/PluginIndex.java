package tv.wanban.service.plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import tv.wanban.service.apps.AppUpdatePolicy;
import tv.wanban.service.market.MiniJson;

/**
 * 插件清单 {@code plugins.json}（wanban-apps 仓库根）的解析与选型（纯 Java，无 Android 类型）。
 *
 * <p>外壳沿用 C-01 清单协议：
 * <pre>
 * { "version": 1, "repo": "https://…/main/", "base": "plugins/", "proxy": "https://gh-proxy.org/",
 *   "items": [ { id, kind, name, version, api, desc, file, size, sha256 } ] }
 * </pre>
 *
 * <p>所有品类共用一个清单，靠 {@code kind} 区分（{@code pad-h5} = 手机手柄网页，
 * 后续 {@code pad-layout} / {@code core} 预留）。不认识的 {@code kind} 直接跳过、
 * 不影响其它条目；单个条目字段不合法只跳过自身并记一条 warning。
 *
 * <p>下载地址 = {@code repo + base + file}，有 {@code proxy} 时加速地址在前、直连回退在后，
 * 与 FC / 小应用清单同一套规则。
 */
public final class PluginIndex {
    public static final int VERSION = 1;
    /** 本宿主支持的插件接口版本；条目 {@code api} 大于它时宿主跳过不用。 */
    public static final int HOST_API = 1;

    /** 手机手柄 H5 页面插件。 */
    public static final String KIND_PAD_H5 = "pad-h5";
    /** 虚拟手柄布局参数包插件（0.5.2.2 起启用；文件是 {@code PadLayout} 的 JSON）。 */
    public static final String KIND_PAD_LAYOUT = "pad-layout";
    /** 模拟器核心插件（仅保留 kind，宿主未实现）。 */
    public static final String KIND_CORE = "core";
    /** 宿主内置手机手柄页对应的版本号：与 v1.0.0 插件同一份内容，首装不会无意义地重下一份。 */
    public static final String BUILTIN_PAD_VERSION = "1.0.0";
    /** v0.5.2.2：内置布局不按插件版本号管理；没装 pad-layout 时一律用宿主内置布局。 */
    public static final String BUILTIN_LAYOUT_VERSION = "";

    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z][a-z0-9-]*(\\.[a-z0-9][a-z0-9-]*)+$");
    private static final Pattern KIND_PATTERN = Pattern.compile("^[a-z][a-z0-9-]*$");
    private static final Pattern VERSION_PATTERN = Pattern.compile("^\\d+\\.\\d+\\.\\d+$");
    private static final Pattern SHA_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    public static final class Item {
        public final String id;
        public final String name;
        public final String kind;
        public final String version;
        public final int api;
        public final String desc;
        public final String file;
        public final long size;
        public final String sha256;
        /** 加速地址（无 proxy 时同直连）与直连回退地址。 */
        public final String url;
        public final String urlFallback;

        Item(String id, String name, String kind, String version, int api, String desc, String file,
             long size, String sha256, String url, String urlFallback) {
            this.id = id;
            this.name = name;
            this.kind = kind;
            this.version = version;
            this.api = api;
            this.desc = desc == null ? "" : desc;
            this.file = file;
            this.size = size;
            this.sha256 = sha256;
            this.url = url == null ? "" : url;
            this.urlFallback = urlFallback == null ? "" : urlFallback;
        }

        public boolean compatible() { return api <= HOST_API; }
    }

    public final int version;
    public final String repo;
    public final String base;
    public final String proxy;
    public final List<Item> items;
    public final List<String> warnings;

    private PluginIndex(int version, String repo, String base, String proxy,
                        List<Item> items, List<String> warnings) {
        this.version = version;
        this.repo = repo;
        this.base = base;
        this.proxy = proxy;
        this.items = Collections.unmodifiableList(items);
        this.warnings = Collections.unmodifiableList(warnings);
    }

    /** 解析一份插件清单；{@code version} 必须为 1。坏条目跳过自身，不影响整份清单。 */
    public static PluginIndex parse(String json) throws MiniJson.ParseException {
        Map<String, Object> root = MiniJson.parseObject(json);
        int version = MiniJson.integer(root, "version", 0);
        if (version != VERSION) {
            throw new MiniJson.ParseException("plugin index version must be " + VERSION + ", got " + version);
        }
        String repo = MiniJson.str(root, "repo", "");
        if (!repo.startsWith("https://")) {
            throw new MiniJson.ParseException("source repo must be https");
        }
        String base = MiniJson.str(root, "base", "");
        String proxy = MiniJson.str(root, "proxy", "");
        List<String> warnings = new ArrayList<String>();
        List<Item> items = new ArrayList<Item>();
        List<Object> rows = MiniJson.list(root, "items");
        if (rows == null) throw new MiniJson.ParseException("plugin items must be an array");
        if (!rows.isEmpty()) {
            for (Object raw : rows) {
                if (!(raw instanceof Map)) {
                    warnings.add("item skipped: not an object");
                    continue;
                }
                @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) raw;
                try {
                    items.add(parseItem(row, repo, base, proxy));
                } catch (MiniJson.ParseException bad) {
                    warnings.add("item skipped: " + bad.getMessage());
                }
            }
        }
        return new PluginIndex(version, repo, base, proxy, items, warnings);
    }

    /** 保留 parse 的逐条诊断能力，只有可生效的清单允许替换上次缓存。 */
    public static PluginIndex parseForCache(String json) throws MiniJson.ParseException {
        PluginIndex index = parse(json);
        if (index.items.isEmpty() && !index.warnings.isEmpty()) {
            throw new MiniJson.ParseException("no valid plugins: " + index.warnings.get(0));
        }
        return index;
    }

    private static Item parseItem(Map<String, Object> row, String repo, String base, String proxy)
            throws MiniJson.ParseException {
        String id = MiniJson.str(row, "id", "");
        if (id.length() > 64 || !ID_PATTERN.matcher(id).matches()) {
            throw new MiniJson.ParseException("bad id: " + id);
        }
        String kind = MiniJson.str(row, "kind", "");
        if (!KIND_PATTERN.matcher(kind).matches()) {
            throw new MiniJson.ParseException("bad kind: " + kind);
        }
        String name = MiniJson.str(row, "name", "");
        if (name.isEmpty()) throw new MiniJson.ParseException("missing name: " + id);
        String version = MiniJson.str(row, "version", "");
        if (!VERSION_PATTERN.matcher(version).matches()) {
            throw new MiniJson.ParseException("bad version: " + id);
        }
        int api = MiniJson.integer(row, "api", 1);
        if (api < 1) throw new MiniJson.ParseException("bad api: " + id);
        String file = MiniJson.str(row, "file", "");
        if (!safeRelative(file)) throw new MiniJson.ParseException("bad file path: " + id);
        long size = MiniJson.number(row, "size", 0);
        if (size <= 0) throw new MiniJson.ParseException("bad size: " + id);
        String sha256 = MiniJson.str(row, "sha256", "");
        if (!SHA_PATTERN.matcher(sha256).matches()) {
            throw new MiniJson.ParseException("bad sha256: " + id);
        }
        String raw = join(repo, base, file);
        String url = raw;
        if (proxy.startsWith("https://")) {
            String gate = proxy.endsWith("/") ? proxy : proxy + "/";
            url = gate + raw;
        }
        return new Item(id, name, kind, version, api, MiniJson.str(row, "desc", ""), file, size,
                sha256, url, raw);
    }

    /** 某品类里可兼容的最新条目；没有返回 null。 */
    public static Item latest(String kind, List<Item> items, int hostApi) {
        Item best = null;
        if (items == null) return null;
        for (Item item : items) {
            if (!kind.equals(item.kind) || item.api > hostApi) continue;
            if (best == null || AppUpdatePolicy.compareVersion(item.version, best.version) > 0) {
                best = item;
            }
        }
        return best;
    }

    /** 清单版本是否比当前版本新（只升不降）。 */
    public static boolean newer(String latest, String current) {
        if (latest == null || latest.isEmpty()) return false;
        if (current == null || current.isEmpty()) return true;
        return AppUpdatePolicy.compareVersion(latest, current) > 0;
    }

    /** {@code repo + base + encode(file)}；{@code repo} 缺尾斜杠时自动补。 */
    public static String join(String repo, String base, String file) {
        String root = repo == null ? "" : repo.trim();
        if (!root.isEmpty() && !root.endsWith("/")) root = root + "/";
        String prefix = base == null ? "" : base.trim();
        while (prefix.startsWith("/")) prefix = prefix.substring(1);
        if (!prefix.isEmpty() && !prefix.endsWith("/")) prefix = prefix + "/";
        return root + prefix + encodePath(file == null ? "" : file);
    }

    private static boolean safeRelative(String path) {
        if (path == null || path.isEmpty() || path.length() > 200) return false;
        if (path.startsWith("/") || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0) return false;
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) return false;
        }
        return true;
    }

    static String encodePath(String path) {
        if (path == null || path.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char ch = path.charAt(i);
            boolean safe = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.' || ch == '~'
                    || ch == '/';
            if (safe) {
                out.append(ch);
                continue;
            }
            byte[] bytes = String.valueOf(ch).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            for (byte b : bytes) {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)));
                out.append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
        }
        return out.toString();
    }
}
