package tv.wanban.service.music;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 轻量声明式源解析器（零外部依赖）：.m3u 节目行与播客 RSS 的 {@code <enclosure url="...">}。
 *
 * <p>只做「取出可播直链 + 展示标题」，绝不执行任何脚本；后续若要接洛雪 JS 源，
 * 应另写一个 {@link MusicProvider} 实现挂在同一组合约后，不改播放核心。
 */
public final class MusicParser {
    public static final int MAX_TRACKS = 200;

    private static final Pattern ITEM = Pattern.compile("<item\\b[^>]*>(.*?)</item>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE = Pattern.compile("<title\\b[^>]*>(.*?)</title>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern ENCLOSURE = Pattern.compile("<enclosure\\b[^>]*\\burl\\s*=\\s*([\"'])(.*?)\\1", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private MusicParser() { }

    /** 依据正文识别源类型：播客 RSS / .m3u / 单条直链。 */
    public static int detect(String text) {
        String t = text == null ? "" : text.trim();
        String low = t.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("<?xml") || low.startsWith("<rss") || low.startsWith("<feed") || low.contains("<enclosure")) {
            return MusicTrack.RSS;
        }
        if (low.startsWith("#extm3u") || low.contains("#extinf:")) return MusicTrack.M3U;
        return MusicTrack.DIRECT;
    }

    /** HLS 直播流（.m3u8）：正文含 #EXT-X- 标签，不能当普通 m3u 列表展开成多条曲目。 */
    public static boolean isHls(String text) {
        return text != null && text.toUpperCase(java.util.Locale.ROOT).contains("#EXT-X-");
    }

    public static List<MusicTrack> parse(String text, String baseUrl, String sourceId, String sourceName, int kind) {
        List<MusicTrack> out = new ArrayList<MusicTrack>();
        if (text == null || text.trim().isEmpty()) return out;
        if (kind == MusicTrack.RSS || (kind == MusicTrack.DIRECT && detect(text) == MusicTrack.RSS)) {
            return parseRss(text, sourceId, sourceName);
        }
        if (kind == MusicTrack.M3U || detect(text) == MusicTrack.M3U) {
            return parseM3u(text, baseUrl, sourceId, sourceName);
        }
        String url = text.trim().split("\\s+")[0];
        if (isPlayableUrl(url)) {
            out.add(new MusicTrack(sourceId, safeName(sourceName), url, MusicTrack.DIRECT, ""));
        }
        return out;
    }

    /** .m3u：支持 #EXTINF 标题与相对路径，跳过注释与空行。 */
    public static List<MusicTrack> parseM3u(String text, String baseUrl, String sourceId, String sourceName) {
        List<MusicTrack> out = new ArrayList<MusicTrack>();
        if (text == null) return out;
        String pending = "";
        for (String line : text.split("\\r?\\n")) {
            String raw = line.trim();
            if (raw.isEmpty()) continue;
            if (raw.startsWith("#EXTINF:")) {
                int comma = raw.indexOf(',');
                pending = comma >= 0 ? clean(raw.substring(comma + 1)) : "";
                continue;
            }
            if (raw.startsWith("#")) continue;
            String url = resolveUrl(baseUrl, raw);
            if (!isPlayableUrl(url)) continue;
            String title = pending.isEmpty() ? safeName(sourceName) : pending;
            out.add(new MusicTrack(sourceId, title, url, MusicTrack.DIRECT, ""));
            pending = "";
            if (out.size() >= MAX_TRACKS) break;
        }
        return out;
    }

    /** 播客 RSS：逐 item 取第一条 enclosure url 与标题；不解析正文、不下载音频。 */
    public static List<MusicTrack> parseRss(String text, String sourceId, String sourceName) {
        List<MusicTrack> out = new ArrayList<MusicTrack>();
        if (text == null) return out;
        Matcher items = ITEM.matcher(text);
        int n = 0;
        while (items.find() && out.size() < MAX_TRACKS) {
            Matcher enc = ENCLOSURE.matcher(items.group(1));
            if (!enc.find()) continue;
            String url = resolveUrl("", unescape(enc.group(2).trim()));
            if (!isPlayableUrl(url)) continue;
            Matcher title = TITLE.matcher(items.group(1));
            String name = title.find() ? clean(title.group(1)) : "";
            if (name.isEmpty()) name = safeName(sourceName) + " · 第 " + (++n) + " 期";
            out.add(new MusicTrack(sourceId, name, url, MusicTrack.DIRECT, ""));
        }
        return out;
    }

    public static String resolveUrl(String base, String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty() || u.contains("://")) return u;
        if (base != null && (base.startsWith("http://") || base.startsWith("https://"))) {
            int slash = base.lastIndexOf('/');
            if (slash >= "https://".length() - 1) return base.substring(0, slash + 1) + u;
        }
        return u;
    }

    /** 音乐直链只看协议：电台流通常没有扩展名，不能用后缀过滤。 */
    public static boolean isPlayableUrl(String url) {
        if (url == null) return false;
        String u = url.trim().toLowerCase(java.util.Locale.ROOT);
        return u.startsWith("http://") || u.startsWith("https://") || u.startsWith("file://");
    }

    public static String clean(String raw) {
        String s = raw == null ? "" : raw.replace("<![CDATA[", "").replace("]]>", "");
        s = unescape(s.replaceAll("<[^>]+>", ""));
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'");
    }

    private static String safeName(String sourceName) {
        String s = clean(sourceName);
        return s.isEmpty() ? "未命名" : s;
    }
}
