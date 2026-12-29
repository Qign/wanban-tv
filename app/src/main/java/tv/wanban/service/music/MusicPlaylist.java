package tv.wanban.service.music;

/**
 * 歌单（「源 → 歌单 → 歌曲」三层里的中间层，纯 Java 无 Android 依赖）。
 *
 * <p>一个源可以展开出 1 个或多个歌单：
 * <ul>
 *   <li>单条电台直链 / .m3u / 播客 RSS：1 个源 = 1 个歌单，歌单 {@code url} 就是源地址；</li>
 *   <li>播客书架（shelves/index.json）：1 个源 = N 个歌单（华语流行 / 老歌怀旧 …），
 *       歌单 {@code url} 指向 shelves/{货架名}.json，点开才加载台列表。</li>
 * </ul>
 * 队列（{@link MusicQueue}）始终只装「当前歌单」的曲目。
 */
public final class MusicPlaylist {
    /** 单条直播流 / 直链：本身就是一首可播曲目。 */
    public static final int KIND_DIRECT = MusicTrack.DIRECT;
    /** .m3u 列表：需要展开成多条曲目。 */
    public static final int KIND_M3U = MusicTrack.M3U;
    /** 播客 RSS：每期一条曲目。 */
    public static final int KIND_RSS = MusicTrack.RSS;
    /** 播客书架里的单个货架：{@code url} 为货架 JSON，内含 stations 台列表。 */
    public static final int KIND_SHELF = 4;
    /** 本地文件（file://）：本身就是一首曲目。 */
    public static final int KIND_LOCAL = MusicTrack.LOCAL;

    public final String id;
    public final String sourceId;
    public final String title;
    /** 副标题（如「10 个电台」「播客 RSS」），可为空。 */
    public final String subtitle;
    /** 加载该歌单曲目所用的地址。 */
    public final String url;
    public final int kind;

    public MusicPlaylist(String id, String sourceId, String title, String subtitle, String url, int kind) {
        this.id = id == null ? "" : id;
        this.sourceId = sourceId == null ? "" : sourceId;
        this.title = title == null ? "" : title.trim();
        this.subtitle = subtitle == null ? "" : subtitle.trim();
        this.url = url == null ? "" : url.trim();
        this.kind = kind;
    }

    /** 歌单稳定主键：源 id + 歌单地址哈希。 */
    public static String idFor(String sourceId, String url) {
        String s = sourceId == null ? "" : sourceId;
        String u = url == null ? "" : url;
        return s + ":" + Integer.toHexString(u.hashCode() & 0x7fffffff);
    }
}
