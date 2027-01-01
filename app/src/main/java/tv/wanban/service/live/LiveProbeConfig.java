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
 * 直播源配置与节目单解析（宿主只保存节目单地址，不内置任何流链接或网页频道地址）。
 *
 * <p>真源在分发仓库 {@code wanban-apps/live-probe.json}（version 2）：
 * {@code {"version":2,"source":"<m3u 节目单地址>"}}，与其它清单同为「在线拉取 + 本地缓存」口径。
 * 远程清单不可用时回落到内置 {@link #DEFAULT_SOURCE}（仅节目单地址，不是播放流）。
 * 同时兼容 {@code #EXTINF} 标准 m3u 与 {@code #genre#} + {@code 名称,URL} 节目单；
 * 频道地址只放行 http(s) 的 .m3u8 / .mp4（VideoView）。v0.5.4.2 起不再接收
 * {@code webview://} 网页地址（解析时直接跳过）；WebView 承载与相关判定保留但不触发。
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
    private static final String GENRE_MARK = ",#genre#";
    private static final String WEBVIEW_PREFIX = "webview://";
    private static final Pattern ATTR_GROUP = Pattern.compile("group-title=\"([^\"]*)\"");
    private static final Pattern ATTR_TVG_NAME = Pattern.compile("tvg-name=\"([^\"]*)\"");

    /** 一个直播/点播频道条目；{@code web=true} 表示走 WebView 的网页源。 */
    public static final class Channel {
        public final String id;
        public final String name;
        public final String group;
        public final String url;
        public final boolean web;

        public Channel(String id, String name, String group, String url) {
            this(id, name, group, url, false);
        }

        public Channel(String id, String name, String group, String url, boolean web) {
            this.id = id;
            this.name = name;
            this.group = group;
            this.url = url;
            this.web = web;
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

    /** 网页频道地址：{@code webview://} + 合法 http(s) 网页，交给 WebView 承载。 */
    public static boolean isWebViewUrl(String url) {
        if (url == null || url.length() > MAX_URL
                || !url.toLowerCase(Locale.US).startsWith(WEBVIEW_PREFIX)) return false;
        return urlPath(url.substring(WEBVIEW_PREFIX.length())) != null;
    }

    /** 去掉 {@code webview://} 前缀，供 WebView.loadUrl 使用；其余地址原样返回。 */
    public static String stripWebViewPrefix(String url) {
        if (url == null) return null;
        return url.toLowerCase(Locale.US).startsWith(WEBVIEW_PREFIX)
                ? url.substring(WEBVIEW_PREFIX.length()) : url;
    }

    /** 是否为受支持的节目单文本：标准 #EXTM3U/#EXTINF 或 #genre# 分组表。 */
    public static boolean looksLikePlaylist(String text) {
        return text != null && (text.contains("#EXTM3U") || text.contains("#EXTINF")
                || text.contains(GENRE_MARK) || text.contains("#genre#"));
    }

    /** A direct HLS source is playable even when it has no channel guide. */
    public static List<Channel> channelsForSource(String source,String text,List<String> warnings) {
        if(text!=null&&isStreamUrl(source)&&(text.contains("#EXT-X-TARGETDURATION:")||text.contains("#EXT-X-STREAM-INF:"))) {
            return Collections.singletonList(new Channel("direct:"+source,"当前直播源","直播",source));
        }
        return parseM3u(text,warnings);
    }

    /** raw.githubusercontent.com 地址 → gh-proxy 镜像地址；其它地址返回 null。 */
    public static String proxyMirror(String url) {
        if (url == null || !url.startsWith(RAW_HOST)) return null;
        return RAW_PROXY_PREFIX + url.substring("https://".length());
    }

    /**
     * 解析节目单，按源内分组首次出现顺序保留；同时兼容两种格式：
     * <ul>
     *   <li>{@code #EXTINF} 名称 / group-title + 下一行 URL</li>
     *   <li>{@code 分组,#genre#} + 多行 {@code 名称,URL}</li>
     * </ul>
     * 频道地址只放行 http(s) 的 .m3u8/.mp4；{@code webview://} 网页地址（v0.5.4.2 起）、
     * 其它协议、元信息分组、广告条目、重名同址重复项与无名称项一律跳过。
     */
    public static List<Channel> parseM3u(String text, List<String> warnings) {
        if (warnings == null) warnings = new ArrayList<String>();
        if (text == null || text.isEmpty()) return Collections.emptyList();
        List<Channel> out = new ArrayList<Channel>();
        Map<String, Boolean> seen = new LinkedHashMap<String, Boolean>();
        String pendingName = null;
        String pendingGroup = null;
        boolean hasExtinf = false;
        String genreGroup = null;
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
            if (line.equals("#genre#") || line.endsWith(GENRE_MARK)) {
                int cut = line.lastIndexOf(GENRE_MARK);
                genreGroup = cut > 0 ? line.substring(0, cut).trim() : "";
                continue;
            }
            if (line.startsWith("#")) continue;

            String name;
            String group;
            String rawUrl;
            boolean web;
            if (hasExtinf) {
                name = pendingName == null ? "" : pendingName.trim();
                group = pendingGroup == null ? "" : pendingGroup.trim();
                rawUrl = line;
                web = false;
                hasExtinf = false;
                pendingName = null;
                pendingGroup = null;
            } else if (genreGroup != null) {
                int comma = line.lastIndexOf(',');
                if (comma <= 0) { warnings.add("m3u channel skipped: bad genre line"); continue; }
                name = line.substring(0, comma).trim();
                rawUrl = line.substring(comma + 1).trim();
                group = genreGroup;
                web = false;
            } else {
                continue;
            }
            if (name.isEmpty()) { warnings.add("m3u channel skipped: no name"); continue; }
            /* v0.5.4.2：直播源只处理 .m3u8 / .mp4 直链，webview:// 网页地址不进入节目单。 */
            if (!isStreamUrl(rawUrl)) { warnings.add("m3u channel skipped: " + name); continue; }
            if (META_GROUP.equals(group) || AD_NAME.equals(name)) {
                warnings.add("m3u meta skipped: " + name);
                continue;
            }
            if (group.isEmpty()) group = DEFAULT_GROUP;
            if (out.size() >= MAX_CHANNELS) break;
            String key = group + "\n" + name + "\n" + rawUrl;
            if (seen.containsKey(key)) { warnings.add("m3u dup skipped: " + name); continue; }
            seen.put(key, Boolean.TRUE);
            out.add(new Channel(rawUrl, name, group, rawUrl, web));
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
