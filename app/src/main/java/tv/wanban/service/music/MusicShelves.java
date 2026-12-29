package tv.wanban.service.music;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tv.wanban.service.market.MiniJson;

/**
 * 播客书架（bb-radio-shelves）JSON 解析（纯 Java，零 Android 依赖，可 JVM 单测）。
 *
 * <p>数据结构：
 * <pre>
 * index.json  : {"shelves":[{"shelf":"华语流行","count":10}, ...], "version":"...", "generated":"..."}
 * {货架}.json : {"shelf":"华语流行","count":10,"stations":[{"name":"...","url_resolved":"...","codec":"AAC"}, ...]}
 * </pre>
 * 一个 index.json 源 → N 个歌单（货架）→ 每个歌单 N 个电台直播流（曲目）。
 */
public final class MusicShelves {
    private MusicShelves() { }

    /** 粗判正文是不是书架索引（含 shelves 数组的 JSON 对象）。 */
    public static boolean looksLikeIndex(String text) {
        if (text == null) return false;
        String t = text.trim();
        return t.startsWith("{") && t.contains("\"shelves\"");
    }

    /** 粗判正文是不是单个货架（含 stations 数组的 JSON 对象）。 */
    public static boolean looksLikeShelf(String text) {
        if (text == null) return false;
        String t = text.trim();
        return t.startsWith("{") && t.contains("\"stations\"");
    }

    /** 解析书架索引为歌单列表；解析失败返回空列表。 */
    @SuppressWarnings("unchecked")
    public static List<MusicPlaylist> parseIndex(String json, String indexUrl, String sourceId) {
        List<MusicPlaylist> out = new ArrayList<MusicPlaylist>();
        if (json == null) return out;
        try {
            Map<String, Object> root = MiniJson.parseObject(json);
            List<Object> rows = MiniJson.list(root, "shelves");
            if (rows == null) return out;
            for (Object raw : rows) {
                if (!(raw instanceof Map)) continue;
                Map<String, Object> row = (Map<String, Object>) raw;
                String name = MiniJson.str(row, "shelf", "").trim();
                if (name.isEmpty()) continue;
                int count = MiniJson.integer(row, "count", 0);
                String url = resolveShelfUrl(indexUrl, name);
                String sub = count > 0 ? count + " 个电台" : "电台直播流";
                out.add(new MusicPlaylist(MusicPlaylist.idFor(sourceId, url), sourceId, name, sub, url,
                        MusicPlaylist.KIND_SHELF));
                if (out.size() >= MusicParser.MAX_TRACKS) break;
            }
        } catch (Exception ignored) {
            /* 非法 JSON 一律按空处理，不阻塞其它源 */
        }
        return out;
    }

    /** 解析单个货架为曲目列表（每条台 = 一条直播流曲目）；解析失败返回空列表。 */
    @SuppressWarnings("unchecked")
    public static List<MusicTrack> parseShelf(String json, String sourceId, String playlistTitle) {
        List<MusicTrack> out = new ArrayList<MusicTrack>();
        if (json == null) return out;
        String fallbackTitle = MusicParser.clean(playlistTitle);
        if (fallbackTitle.isEmpty()) fallbackTitle = "未命名电台";
        try {
            Map<String, Object> root = MiniJson.parseObject(json);
            List<Object> rows = MiniJson.list(root, "stations");
            if (rows == null) return out;
            for (Object raw : rows) {
                if (!(raw instanceof Map)) continue;
                Map<String, Object> row = (Map<String, Object>) raw;
                String url = MiniJson.str(row, "url_resolved", "").trim();
                if (url.isEmpty()) url = MiniJson.str(row, "url", "").trim();
                if (!MusicParser.isPlayableUrl(url)) continue;
                String name = MusicParser.clean(MiniJson.str(row, "name", ""));
                if (name.isEmpty()) name = fallbackTitle;
                out.add(new MusicTrack(sourceId, name, url, MusicTrack.DIRECT, ""));
                if (out.size() >= MusicParser.MAX_TRACKS) break;
            }
        } catch (Exception ignored) {
            /* 非法 JSON 按空处理 */
        }
        return out;
    }

    /** 货架地址 = index.json 同目录下的 percent-encoded（货架名）.json。 */
    public static String resolveShelfUrl(String indexUrl, String shelfName) {
        String base = indexUrl == null ? "" : indexUrl.trim();
        int q = base.indexOf('?');
        if (q >= 0) base = base.substring(0, q);
        int slash = base.lastIndexOf('/');
        String dir = slash >= 0 ? base.substring(0, slash + 1) : base;
        /* 内部索引直接取原始 URL 串拼接（索引地址自身可能含转义字符），只转义货架名。 */
        return dir + encodePathSegment(shelfName == null ? "" : shelfName) + ".json";
    }

    /** UTF-8 percent-encoding，保留 RFC 3986 unreserved 字符。 */
    public static String encodePathSegment(String raw) {
        byte[] bytes = (raw == null ? "" : raw).getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (byte b : bytes) {
            int c = b & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xf, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(c & 0xf, 16)));
            }
        }
        return sb.toString();
    }
}
