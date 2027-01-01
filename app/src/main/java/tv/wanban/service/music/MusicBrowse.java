package tv.wanban.service.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Browsing is independent of the playback queue; generations reject late source callbacks. */
public final class MusicBrowse {
    public final String playlistId,title,message;
    public final List<MusicTrack> tracks;
    public final boolean loading;
    public final long generation;
    private MusicBrowse(String id,String title,List<MusicTrack> tracks,boolean loading,String message,long generation) {
        this.playlistId=id;this.title=title;this.tracks=Collections.unmodifiableList(new ArrayList<>(tracks));
        this.loading=loading;this.message=message;this.generation=generation;
    }
    public static MusicBrowse empty() {return new MusicBrowse("","",Collections.emptyList(),false,"",0);}
    public MusicBrowse open(MusicPlaylist playlist) {
        return open(playlist, Collections.emptyList());
    }
    public MusicBrowse open(MusicPlaylist playlist, List<MusicTrack> cached) {
        return new MusicBrowse(playlist.id,playlist.title,cached,true,"",generation+1);
    }
    public MusicBrowse cached(long token, List<MusicTrack> result) {
        if (token != generation || !loading || result == null || result.isEmpty()) return this;
        return new MusicBrowse(playlistId,title,result,true,"",generation);
    }
    public MusicBrowse cancel() {return new MusicBrowse("","",Collections.emptyList(),false,"",generation+1);}
    public MusicBrowse complete(long token,List<MusicTrack> result) {
        if(token!=generation || !loading)return this;
        List<MusicTrack> safe=result==null?Collections.emptyList():result;
        if (safe.isEmpty() && !tracks.isEmpty())
            return new MusicBrowse(playlistId,title,tracks,false,"更新失败，使用已缓存列表",generation);
        return new MusicBrowse(playlistId,title,safe,false,safe.isEmpty()?"载入失败，请返回歌单后重试":"",generation);
    }
}
