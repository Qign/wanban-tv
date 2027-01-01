package tv.wanban.service.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 当前音乐源的歌单库只读快照（源 → 歌单 这一层），供大厅音乐面板绘制与切换。
 *
 * <p>纯数据结构，不含 Android 依赖，可在 JVM 单测直接构造。
 */
public final class MusicLibrary {
    public final List<MusicPlaylist> playlists;
    /** 当前正在播放/载入的歌单下标；-1 表示还没有选中歌单。 */
    public final int current;
    /** 正在解析源或载入歌单曲目。 */
    public final boolean loading;
    public final String sourceId;
    public final String sourceName;
    public final String message;

    public MusicLibrary(List<MusicPlaylist> playlists, int current, boolean loading,
            String sourceId, String sourceName) {
        this(playlists, current, loading, sourceId, sourceName, "");
    }

    public MusicLibrary(List<MusicPlaylist> playlists, int current, boolean loading,
            String sourceId, String sourceName, String message) {
        this.playlists = Collections.unmodifiableList(
                playlists == null ? new ArrayList<MusicPlaylist>() : new ArrayList<MusicPlaylist>(playlists));
        this.current = current;
        this.loading = loading;
        this.sourceId = sourceId == null ? "" : sourceId;
        this.sourceName = sourceName == null ? "" : sourceName;
        this.message = message == null ? "" : message;
    }

    public static MusicLibrary empty() {
        return new MusicLibrary(new ArrayList<MusicPlaylist>(), -1, false, "", "");
    }

    public int size() { return playlists.size(); }

    public MusicPlaylist get(int index) {
        return index >= 0 && index < playlists.size() ? playlists.get(index) : null;
    }

    public String currentTitle() {
        MusicPlaylist p = get(current);
        return p == null ? "" : p.title;
    }
}
