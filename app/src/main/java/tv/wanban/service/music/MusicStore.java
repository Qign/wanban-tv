package tv.wanban.service.music;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tv.wanban.service.market.MiniJson;

/**
 * 音乐持久化（收藏 / 队列 / 独立开关），schemaVersion=1；读取失败回退默认值，不阻塞启动。
 *
 * <p>直链曲目与元数据一并落盘以便重启后恢复队列（评估稿 §六「重启恢复队列但停在暂停态」）；
 * 换链结果 {@link MusicTrack.PlaybackSource} 只留内存、不落盘。
 */
public final class MusicStore {
    private static final String TAG = "WanbanMusic";
    private static final String PREFS = "wanban_music";
    private static final String KEY_SCHEMA = "schema_version";
    private static final String KEY_MUSIC_ON = "music_on";
    private static final String KEY_FAVORITES = "favorites";
    private static final String KEY_QUEUE = "queue";
    private static final String KEY_INDEX = "index";
    private static final String KEY_LIBRARY = "library";
    private static final String KEY_PLAYLIST_INDEX = "playlist_index";
    private static final String KEY_SOURCE_ID = "library_source_id";
    private static final String KEY_SOURCE_NAME = "library_source_name";

    private static MusicStore instance;
    private final SharedPreferences prefs;

    private MusicStore(Context context) {
        Context app = context.getApplicationContext();
        this.prefs = (app == null ? context : app).getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized MusicStore get(Context context) {
        if (instance == null && context != null) instance = new MusicStore(context);
        return instance;
    }

    public int schemaVersion() { return prefs.getInt(KEY_SCHEMA, 1); }

    public String playingPlaylistId() { return prefs.getString("playing_playlist_id", ""); }
    public String playingPlaylistTitle() { return prefs.getString("playing_playlist_title", ""); }
    public void savePlayingPlaylist(String id, String title) {
        prefs.edit().putString("playing_playlist_id", id).putString("playing_playlist_title", title).apply();
    }

    public boolean musicOn() { return prefs.getBoolean(KEY_MUSIC_ON, true); }

    public void saveMusicOn(boolean on) {
        prefs.edit().putInt(KEY_SCHEMA, 1).putBoolean(KEY_MUSIC_ON, on).apply();
    }

    public Set<String> favorites() {
        Set<String> out = new HashSet<String>();
        try {
            List<Object> raw = MiniJson.list(MiniJson.parseObject("{\"a\":" + prefs.getString(KEY_FAVORITES, "[]") + "}"), "a");
            if (raw != null) out.addAll(MiniJson.strings(raw));
        } catch (Exception error) {
            Log.w(TAG, "favorites unreadable: " + error);
        }
        return out;
    }

    public void saveFavorites(Set<String> keys) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        if (keys != null) {
            for (String key : keys) {
                if (key == null || key.isEmpty()) continue;
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(escape(key)).append('"');
            }
        }
        prefs.edit().putString(KEY_FAVORITES, sb.append(']').toString()).apply();
    }

    public void saveQueue(List<MusicTrack> tracks, int index, boolean musicOn) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < tracks.size() && i < MusicQueue.MAX_QUEUE; i++) {
            MusicTrack t = tracks.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"s\":\"").append(escape(t.sourceId)).append('"')
                    .append(",\"t\":\"").append(escape(t.title)).append('"')
                    .append(",\"u\":\"").append(escape(t.url)).append('"')
                    .append(",\"k\":").append(t.kind)
                    .append(",\"h\":\"").append(escape(t.headers)).append("\"}");
        }
        sb.append(']');
        prefs.edit().putInt(KEY_SCHEMA, 1).putBoolean(KEY_MUSIC_ON, musicOn)
                .putString(KEY_QUEUE, sb.toString()).putInt(KEY_INDEX, index).apply();
    }

    /** Keep metadata independently of the current queue, so favorites survive switching sources. */
    public void saveFavoriteTracks(List<MusicTrack> tracks) {
        List<Object> rows = new ArrayList<>();
        for (MusicTrack track : tracks) {
            Map<String,Object> row = new java.util.LinkedHashMap<>();
            row.put("s",track.sourceId); row.put("t",track.title); row.put("u",track.url);
            row.put("k",track.kind); row.put("h",track.headers); rows.add(row);
        }
        prefs.edit().putString("favorite_tracks",MiniJson.stringify(rows)).apply();
    }

    public List<MusicTrack> favoriteTracks() {
        List<MusicTrack> tracks = new ArrayList<>();
        try {
            List<Object> rows=MiniJson.list(MiniJson.parseObject("{\"items\":"+prefs.getString("favorite_tracks","[]")+"}"),"items");
            if(rows!=null) for(Object row:rows) if(row instanceof Map) {
                @SuppressWarnings("unchecked") Map<String,Object> m=(Map<String,Object>)row;
                MusicTrack track=new MusicTrack(MiniJson.str(m,"s",""),MiniJson.str(m,"t",""),
                        MiniJson.str(m,"u",""),MiniJson.integer(m,"k",0),MiniJson.str(m,"h",""));
                if(MusicParser.isPlayableUrl(track.url))tracks.add(track);
            }
        } catch(Exception error) { Log.w(TAG,"favorite tracks unreadable",error); }
        return tracks;
    }

    public QueueState restoreQueue() {
        List<MusicTrack> tracks = new ArrayList<MusicTrack>();
        int index = -1;
        try {
            List<Object> raw = MiniJson.list(MiniJson.parseObject("{\"a\":" + prefs.getString(KEY_QUEUE, "[]") + "}"), "a");
            if (raw != null) {
                for (Object row : raw) {
                    if (!(row instanceof Map)) continue;
                    @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) row;
                    MusicTrack t = new MusicTrack(MiniJson.str(m, "s", ""), MiniJson.str(m, "t", ""),
                            MiniJson.str(m, "u", ""), MiniJson.integer(m, "k", MusicTrack.DIRECT),
                            MiniJson.str(m, "h", ""));
                    if (MusicParser.isPlayableUrl(t.url)) tracks.add(t);
                }
            }
            index = prefs.getInt(KEY_INDEX, -1);
            if (index < 0 || index >= tracks.size()) index = tracks.isEmpty() ? -1 : 0;
        } catch (Exception error) {
            Log.w(TAG, "queue unreadable: " + error);
            tracks.clear();
            index = -1;
        }
        return new QueueState(tracks, index, musicOn());
    }

    /**
     * 保存当前源的歌单列表（源 → 歌单 这一层）。
     * 重启后大厅音乐面板仍能列出歌单、切换歌单，不需要重新解析源。
     */
    public void saveLibrary(List<MusicPlaylist> playlists, int index, String sourceId, String sourceName) {
        StringBuilder sb = new StringBuilder("[");
        if (playlists != null) {
            for (int i = 0; i < playlists.size(); i++) {
                MusicPlaylist p = playlists.get(i);
                if (i > 0) sb.append(',');
                sb.append("{\"i\":\"").append(escape(p.id)).append('"')
                        .append(",\"s\":\"").append(escape(p.sourceId)).append('"')
                        .append(",\"t\":\"").append(escape(p.title)).append('"')
                        .append(",\"d\":\"").append(escape(p.subtitle)).append('"')
                        .append(",\"u\":\"").append(escape(p.url)).append('"')
                        .append(",\"k\":").append(p.kind).append('}');
            }
        }
        sb.append(']');
        prefs.edit().putString(KEY_LIBRARY, sb.toString())
                .putInt(KEY_PLAYLIST_INDEX, index)
                .putString(KEY_SOURCE_ID, sourceId == null ? "" : sourceId)
                .putString(KEY_SOURCE_NAME, sourceName == null ? "" : sourceName)
                .apply();
    }

    public LibraryState restoreLibrary() {
        List<MusicPlaylist> playlists = new ArrayList<MusicPlaylist>();
        int index = -1;
        try {
            List<Object> raw = MiniJson.list(MiniJson.parseObject("{\"a\":" + prefs.getString(KEY_LIBRARY, "[]") + "}"), "a");
            if (raw != null) {
                for (Object row : raw) {
                    if (!(row instanceof Map)) continue;
                    @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) row;
                    String url = MiniJson.str(m, "u", "");
                    if (url.isEmpty()) continue;
                    playlists.add(new MusicPlaylist(
                            MiniJson.str(m, "i", ""),
                            MiniJson.str(m, "s", ""),
                            MiniJson.str(m, "t", ""),
                            MiniJson.str(m, "d", ""),
                            url,
                            MiniJson.integer(m, "k", MusicPlaylist.KIND_DIRECT)));
                }
            }
            index = prefs.getInt(KEY_PLAYLIST_INDEX, -1);
            if (index < -1 || index >= playlists.size()) index = -1;
        } catch (Exception error) {
            Log.w(TAG, "library unreadable: " + error);
            playlists.clear();
            index = -1;
        }
        return new LibraryState(playlists, index,
                prefs.getString(KEY_SOURCE_ID, ""), prefs.getString(KEY_SOURCE_NAME, ""));
    }

    public static final class LibraryState {
        public final List<MusicPlaylist> playlists;
        public final int index;
        public final String sourceId;
        public final String sourceName;

        LibraryState(List<MusicPlaylist> playlists, int index, String sourceId, String sourceName) {
            this.playlists = playlists;
            this.index = index;
            this.sourceId = sourceId == null ? "" : sourceId;
            this.sourceName = sourceName == null ? "" : sourceName;
        }
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else sb.append(c);
        }
        return sb.toString();
    }

    public static final class QueueState {
        public final List<MusicTrack> tracks;
        public final int index;
        public final boolean musicOn;

        QueueState(List<MusicTrack> tracks, int index, boolean musicOn) {
            this.tracks = tracks;
            this.index = index;
            this.musicOn = musicOn;
        }
    }

    public static synchronized void reset() { instance = null; }
}
