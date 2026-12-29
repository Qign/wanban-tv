package tv.wanban.service.music;

import java.util.List;

/**
 * 源解析 / 换链接口（「源 → 歌单 → 歌曲」三层解析）。
 *
 * <p>实现方负责把一条用户源地址拆成歌单列表（{@link #playlists}），
 * 以及按需把某个歌单展开成曲目列表（{@link #tracks}）；
 * 播放核心、状态机与队列只认曲目，不认来源。
 */
public interface MusicProvider {
    String id();

    String kind();

    /** 后台线程调用：把一条用户源地址展开为歌单列表（至少 1 个；失败返回空）。 */
    List<MusicPlaylist> playlists(String url, String sourceId, String sourceName);

    /** 后台线程调用：加载某个歌单的曲目列表（失败返回空）。 */
    List<MusicTrack> tracks(MusicPlaylist playlist, String sourceName);

    /** 后台线程调用：给定曲目换出可播 URL + 请求头（时效源在此续链）。 */
    MusicTrack.PlaybackSource resolve(MusicTrack track);
}
