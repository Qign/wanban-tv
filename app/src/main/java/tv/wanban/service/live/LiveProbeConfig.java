package tv.wanban.service.live;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tv.wanban.service.market.MiniJson;

/**
 * 直播源配置与 m3u 节目单解析（宿主只保存节目单地址，不内置任何流链接）。
 *
 * <p>真源在分发仓库 {@code wanban-apps/live-probe.json}（version 2）：
 * {@code {"version":2,"source":"<m3u 节目单地址>"}}，与其它清单同为「在线拉取 + 本地缓存」口径。
 * 远程清单不可用时回落到内置 {@link #DEFAULT_SOURCE}（仅节目单地址，不是播放流）。
 * 本类保持纯 Java 以便单测。
 */
public final class LiveProbeConfig {
    public static final int VERSION = 2;
    public static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/Qign/wanban-apps/main/live-probe.json";
    public static final String PROXY_URL =
            "https://gh-proxy.com/raw.githubusercontent.com/Qign/wanban-apps/main/live-probe.json";
    /** 远程清单不可用时的内置兜底直播源：IPTV 开源仓库的 m3u 节目单地址（不是播放流）。 */
    public static final String DEFAULT_SOURCE =
            "https://raw.githubusercontent.com/vbskycn/iptv/refs/heads/master/tv/iptv4.m3u";
    /** GitHub raw 镜像前缀（与远程清单同源代理）。 */
    public static final String RAW_PROXY_PREFIX = "https://gh-proxy.com/";
    private static final String RAW_HOST = "https://raw.githubusercontent.com/";

    private static final int MAX_CHANNELS = 2000;
    private static final int MAX_URL = 1024;
    /** 源内非频道条目：元信息分组与作者广告位，解析时跳过。 */
    private static final String META_GROUP = "更新时间";
    private static final String AD_NAME = "支持作者";
    private static final String DEFAULT_GROUP = "其他";
    private static final Pattern ATTR_GROUP = Pattern.compile("group-title=\"([^\"]*)\"");
    private static final Pattern ATTR_TVG_NAME = Pattern.compile("tvg-name=\"([^\"]*)\"");

    /** 一个直播/点播频道条目。 */
    public static final class Channel {
        public final String id;
        public final String name;
        public final String group;
        public final String url;

        public Channel(String id, String name, String group, String url) {
            this.id = id;
            this.name = name;
            this.group = group;
            this.url = url;
        }
    }

    private LiveProbeConfig() { }

    /**
     * 解析远程 live-probe.json，取出节目单地址；version 不符抛 ParseException，source 不合法返回 null。
     */
    public static String parseSource(String json, List<String> warnings)
            throws MiniJson.ParseException {
        if (warnings == null) warnings = new ArrayList<String>();
        if (json == null || json.trim().isEmpty()) return null;
        Map<String, Object> root = MiniJson.parseObject(json);
        if (MiniJson.integer(root, "version", 0) != VERSION) {
            throw new MiniJson.ParseException("live-probe version must be " + VERSION);
        }
        String source = MiniJson.str(root, "source", "").trim();
        if (!isM3uUrl(source)) {
            warnings.add("bad live source url: " + source);
            return null;
        }
        return source;
    }

    /** 节目单地址：http/https 且路径以 .m3u / .m3u8 结尾（query 允许）。 */
    public static boolean isM3uUrl(String url) {
        String path = urlPath(url);
        return path != null && (path.endsWith(".m3u") || path.endsWith(".m3u8"));
    }

    /** 可播放流地址：http/https 且路径以 .m3u8（HLS 直播）或 .mp4（点播，如春晚分组）结尾。 */
    public static boolean isStreamUrl(String url) {
        String path = urlPath(url);
        return path != null && (path.endsWith(".m3u8") || path.endsWith(".mp4"));
    }

    /** raw.githubusercontent.com 地址 → gh-proxy 镜像地址；其它地址返回 null。 */
    public static String proxyMirror(String url) {
        if (url == null || !url.startsWith(RAW_HOST)) return null;
        return RAW_PROXY_PREFIX + url.substring("https://".length());
    }

    /**
     * 解析 m3u 节目单（#EXTINF 名称 / group-title + 下一行 URL），按源内分组首次出现顺序保留。
     * 跳过：非 http(s) 或非 m3u8/mp4 的地址、元信息分组、广告条目、重名同址重复项与无名称项。
     */
    public static List<Channel> parseM3u(String text, List<String> warnings) {
        if (warnings == null) warnings = new ArrayList<String>();
        if (text == null || text.isEmpty()) return Collections.emptyList();
        List<Channel> out = new ArrayList<Channel>();
        Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>();
        String pendingName = null;
        String pendingGroup = null;
        boolean hasExtinf = false;
        for (String rawLine : text.split("\r?\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                hasExtinf = true;
                pendingName = parseExtName(line);
                Matcher groupMatcher = ATTR_GROUP.matcher(line);
                pendingGroup = groupMatcher.find() ? groupMatcher.group(1).trim() : "";
                continue;
            }
            if (line.startsWith("#")) continue;
            if (!hasExtinf) continue;
            String name = pendingName == null ? "" : pendingName.trim();
            String group = pendingGroup == null ? "" : pendingGroup.trim();
            hasExtinf = false;
            pendingName = null;
            pendingGroup = null;
            if (name.isEmpty()) { warnings.add("m3u channel skipped: no name"); continue; }
            if (!isStreamUrl(line)) { warnings.add("m3u channel skipped: " + name); continue; }
            if (META_GROUP.equals(group) || AD_NAME.equals(name)) {
                warnings.add("m3u meta skipped: " + name);
                continue;
            }
            if (group.isEmpty()) group = DEFAULT_GROUP;
            if (out.size() >= MAX_CHANNELS) break;
            String key = group + "\n" + name + "\n" + line;
            if (seen.containsKey(key)) { warnings.add("m3u dup skipped: " + name); continue; }
            seen.put(key, Boolean.TRUE);
            out.add(new Channel(line, name, group, line));
        }
        return out;
    }

    /** EXTINF 行名称：引号外第一个逗号之后的部分；没有逗号时退回 tvg-name 属性。 */
    private static String parseExtName(String line) {
        boolean inQuote = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') inQuote = !inQuote;
            else if (ch == ',' && !inQuote) return line.substring(i + 1).trim();
        }
        Matcher matcher = ATTR_TVG_NAME.matcher(line);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    /** 提取小写路径（去 query 与 fragment）；非 http/https 或超长返回 null。 */
    private static String urlPath(String url) {
        if (url == null || url.isEmpty() || url.length() > MAX_URL) return null;
        String lower = url.toLowerCase(Locale.US);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return null;
        int cut = lower.indexOf('?');
        String path = cut >= 0 ? lower.substring(0, cut) : lower;
        int hash = path.indexOf('#');
        if (hash >= 0) path = path.substring(0, hash);
        return path;
    }
}
