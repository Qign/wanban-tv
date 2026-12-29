package tv.wanban.service.music;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 声明式直链 Provider：单条音频流 / HLS 直播 / .m3u 列表 / 播客 RSS / 播客书架 JSON。
 *
 * <p>两级解析：
 * <ul>
 *   <li>{@link #playlists}：识别源类型——书架索引（或内置书架预设）展开成 N 个歌单；
 *       RSS / .m3u / 单条直链 = 1 个歌单。</li>
 *   <li>{@link #tracks}：按歌单地址取曲目——书架歌单读取 shelves/{货架名}.json 的 stations；
 *       RSS / .m3u 展开 enclosure / 列表行；单条直链 / HLS 本身就是一首曲目。</li>
 * </ul>
 *
 * <p>所有网络请求都在后台线程执行；8 秒连接读超时，最多读 2 MB 正文（播客 RSS / m3u 足够，
 * 不会把在线电台的无尽流读进内存）。音频流只探测到足以判类型的字节即关闭连接。
 */
public final class DirectUrlProvider implements MusicProvider {
    private static final int TIMEOUT_MS = 8000;
    private static final int MAX_BODY = 2 * 1024 * 1024;
    private static final int SNIFF_BYTES = 64 * 1024;
    private static final String UA = "WanbanTV/0.5.5.5 (Android TV)";

    /**
     * playlists() 探测 RSS 时已下载并解析出的曲目：tracks() 直接复用，避免二次拉取整份 feed。
     * 只在内存暂存最近几个歌单，进程重启后 tracks() 重新按歌单地址拉取。
     */
    private static final Map<String, List<MusicTrack>> PENDING = Collections.synchronizedMap(
            new LinkedHashMap<String, List<MusicTrack>>(8, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, List<MusicTrack>> eldest) {
                    return size() > 4;
                }
            });

    @Override public String id() { return "direct"; }

    @Override public String kind() { return "direct-m3u-rss-shelves"; }

    @Override public List<MusicPlaylist> playlists(String url, String sourceId, String sourceName) {
        List<MusicPlaylist> out = new ArrayList<MusicPlaylist>();
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return out;
        if (MusicPresets.isPreset(u)) {
            return loadShelvesIndex(MusicPresets.resolveUrl(u), sourceId);
        }
        if (!MusicParser.isPlayableUrl(u)) return out;
        String show = MusicParser.clean(sourceName);
        if (show.isEmpty()) show = "未命名音乐源";
        if (u.startsWith("file://")) {
            out.add(new MusicPlaylist(MusicPlaylist.idFor(sourceId, u), sourceId, show, "本地文件",
                    u, MusicPlaylist.KIND_DIRECT));
            return out;
        }
        Fetch f = fetch(u);
        if (f == null) return out;
        if (MusicShelves.looksLikeIndex(f.text)) {
            List<MusicPlaylist> shelves = MusicShelves.parseIndex(f.text, f.finalUrl, sourceId);
            if (!shelves.isEmpty()) return shelves;
        }
        if (MusicShelves.looksLikeShelf(f.text)) {
            String shelfName = shelfTitle(f.text, show);
            out.add(new MusicPlaylist(MusicPlaylist.idFor(sourceId, f.finalUrl), sourceId, shelfName,
                    "单货架", f.finalUrl, MusicPlaylist.KIND_SHELF));
            return out;
        }
        int detected = MusicParser.detect(f.text);
        if (detected == MusicTrack.RSS) {
            MusicPlaylist p = new MusicPlaylist(MusicPlaylist.idFor(sourceId, f.finalUrl), sourceId, show,
                    "播客 RSS", f.finalUrl, MusicPlaylist.KIND_RSS);
            List<MusicTrack> tracks = MusicParser.parse(f.text, f.finalUrl, sourceId, show, MusicTrack.RSS);
            if (!tracks.isEmpty()) PENDING.put(p.id, tracks);
            out.add(p);
            return out;
        }
        if (detected == MusicTrack.M3U && !MusicParser.isHls(f.text)) {
            out.add(new MusicPlaylist(MusicPlaylist.idFor(sourceId, f.finalUrl), sourceId, show,
                    "M3U 列表", f.finalUrl, MusicPlaylist.KIND_M3U));
            return out;
        }
        /* 网页首页 / HTML 文本：不是可播流，拒绝而不是硬塞给 MediaPlayer。 */
        if (isHtml(f.text) || f.contentType.contains("text/html")) return out;
        /* 裸音频流与 HLS（#EXT-X-，.m3u8）都按单条直播流处理，不展开 m3u。 */
        out.add(new MusicPlaylist(MusicPlaylist.idFor(sourceId, f.finalUrl), sourceId, show,
                MusicParser.isHls(f.text) ? "HLS 直播" : "电台直链", f.finalUrl, MusicPlaylist.KIND_DIRECT));
        return out;
    }

    @Override public List<MusicTrack> tracks(MusicPlaylist playlist, String sourceName) {
        List<MusicTrack> out = new ArrayList<MusicTrack>();
        if (playlist == null) return out;
        String fallback = MusicParser.clean(sourceName);
        String title = playlist.title == null || playlist.title.isEmpty() ? fallback : playlist.title;
        if (playlist.kind == MusicPlaylist.KIND_DIRECT || playlist.kind == MusicPlaylist.KIND_LOCAL) {
            if (MusicParser.isPlayableUrl(playlist.url)) {
                out.add(new MusicTrack(playlist.sourceId, MusicParser.clean(title), playlist.url,
                        MusicTrack.DIRECT, ""));
            }
            return out;
        }
        if (playlist.kind == MusicPlaylist.KIND_SHELF) {
            Fetch f = fetch(playlist.url);
            if (f == null) return out;
            return MusicShelves.parseShelf(f.text, playlist.sourceId, title);
        }
        List<MusicTrack> cached = PENDING.remove(playlist.id);
        if (cached != null && !cached.isEmpty()) return cached;
        Fetch f = fetch(playlist.url);
        if (f == null) return out;
        int kind = playlist.kind == MusicPlaylist.KIND_M3U ? MusicTrack.M3U : MusicTrack.RSS;
        int detected = MusicParser.detect(f.text);
        if (detected == MusicTrack.RSS || (detected == MusicTrack.M3U && !MusicParser.isHls(f.text))) {
            kind = detected;
        }
        return MusicParser.parse(f.text, f.finalUrl, playlist.sourceId, fallback, kind);
    }

    @Override public MusicTrack.PlaybackSource resolve(MusicTrack track) {
        return track == null ? new MusicTrack.PlaybackSource("", "", 0L) : track.resolve();
    }

    /** 书架索引 → 歌单列表（内置预设与用户自加 index.json 共用）。 */
    private static List<MusicPlaylist> loadShelvesIndex(String indexUrl, String sourceId) {
        Fetch f = fetch(indexUrl);
        if (f == null) return new ArrayList<MusicPlaylist>();
        return MusicShelves.parseIndex(f.text, f.finalUrl, sourceId);
    }

    private static String shelfTitle(String json, String fallback) {
        try {
            Map<String, Object> root = tv.wanban.service.market.MiniJson.parseObject(json);
            String name = tv.wanban.service.market.MiniJson.str(root, "shelf", "").trim();
            if (!name.isEmpty()) return name;
        } catch (Exception ignored) { }
        return fallback;
    }

    private static final class Fetch {
        final String finalUrl;
        final String contentType;
        final String text;

        Fetch(String finalUrl, String contentType, String text) {
            this.finalUrl = finalUrl;
            this.contentType = contentType;
            this.text = text;
        }
    }

    private static Fetch fetch(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Accept",
                    "audio/*, application/xml, text/xml, application/json, audio/x-mpegurl, */*;q=0.5");
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) return null;
            String ct = conn.getContentType() == null ? "" : conn.getContentType().toLowerCase(Locale.ROOT);
            byte[] head = readHead(conn.getInputStream(), isTextLike(ct) ? MAX_BODY : SNIFF_BYTES);
            return new Fetch(conn.getURL().toExternalForm(), ct, new String(head, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean isTextLike(String ct) {
        return ct.contains("xml") || ct.contains("m3u") || ct.contains("text/plain")
                || ct.contains("json");
    }

    private static boolean isHtml(String text) {
        String low = text.trim().toLowerCase(Locale.ROOT);
        return low.startsWith("<!doctype html") || low.startsWith("<html") || low.startsWith("<head");
    }

    private static byte[] readHead(InputStream in, int limit) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limit, 8192));
        byte[] buf = new byte[8192];
        int total = 0;
        while (total < limit) {
            int read = in.read(buf, 0, Math.min(buf.length, limit - total));
            if (read < 0) break;
            out.write(buf, 0, read);
            total += read;
            /* 音频流无需继续读；只要拿到足够判类型的头部就停。 */
            if (total >= 4096 && !looksLikeMarkup(out)) break;
        }
        return out.toByteArray();
    }

    private static boolean looksLikeMarkup(ByteArrayOutputStream head) {
        byte[] b = head.toByteArray();
        String start = new String(b, 0, Math.min(b.length, 64), StandardCharsets.UTF_8)
                .trim().toLowerCase(Locale.ROOT);
        /* .m3u / RSS / 书架 JSON 是文本文件，需读完整个列表；音频流只取头部即停。 */
        if (start.startsWith("#extm3u") || start.startsWith("<?xml") || start.startsWith("<rss")
                || start.startsWith("{") || start.startsWith("[")) return true;
        int n = Math.min(b.length, 256);
        for (int i = 0; i < n; i++) {
            if (b[i] == '<') return true;
            if (b[i] > 32 && b[i] < 127) continue;
            break;
        }
        return false;
    }
}
