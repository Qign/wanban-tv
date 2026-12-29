package tv.wanban.service.music;

/**
 * 宿主播放核心的来源无关曲目对象（评估稿 §五「留口子」：核心只认曲目对象 + 可播 URL + 请求头，不认来源）。
 *
 * <p>不含 Android 依赖；{@code headers} 为可选的原始 HTTP 头（每行 {@code Name: Value}），
 * 为将来需要自定义 Header / Referer 的源预留，当前直链源一律为空。
 */
public final class MusicTrack {
    public static final int DIRECT = 0;
    public static final int M3U = 1;
    public static final int RSS = 2;
    public static final int LOCAL = 3;

    public final String sourceId;
    public final String title;
    public final String url;
    public final int kind;
    public final String headers;

    public MusicTrack(String sourceId, String title, String url, int kind, String headers) {
        this.sourceId = sourceId == null ? "" : sourceId;
        this.title = title == null ? "" : title;
        this.url = url == null ? "" : url.trim();
        this.kind = kind;
        this.headers = headers == null ? "" : headers.trim();
    }

    /** 收藏主键：sourceId + url 的稳定哈希，同一个源下线后收藏仍可展示。 */
    public String key() {
        int hash = url.hashCode() & 0x7fffffff;
        return sourceId + ":" + Integer.toHexString(hash);
    }

    public String displayTitle() {
        if (!title.isEmpty()) return title;
        int q = url.indexOf('?');
        String path = q >= 0 ? url.substring(0, q) : url;
        int slash = path.lastIndexOf('/');
        String tail = slash >= 0 ? path.substring(slash + 1) : path;
        return tail.isEmpty() ? url : tail;
    }

    /** 解析结果仅在内存中短时存在，不落盘（评估稿 §5.1）。 */
    public PlaybackSource resolve() {
        return new PlaybackSource(url, headers, 0L);
    }

    public static final class PlaybackSource {
        public final String url;
        public final String headers;
        public final long expiresAt;

        public PlaybackSource(String url, String headers, long expiresAt) {
            this.url = url == null ? "" : url.trim();
            this.headers = headers == null ? "" : headers.trim();
            this.expiresAt = expiresAt;
        }
    }
}
