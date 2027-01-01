package tv.wanban.service.music;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class MusicTrackCacheTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private MusicPlaylist list(String source,String url){return new MusicPlaylist("same-id",source,"电台歌单","",url,MusicPlaylist.KIND_SHELF);}
    private MusicTrack track(){return new MusicTrack("source","名称\n带引号\"与斜线\\","https://example.invalid/radio",MusicTrack.DIRECT,"X-Test: fixture");}
    @Test public void restartingRetainsDirectoryAndDoesNotMixSourcesOrChangedAddresses() throws Exception {
        MusicPlaylist playlist=list("source","https://example.invalid/list");
        MusicTrackCache cache=new MusicTrackCache(temporary.getRoot());
        List<MusicTrack> input=new ArrayList<>(Arrays.asList(track()));
        cache.put(playlist,input,1000);input.clear();
        MusicTrackCache restarted=new MusicTrackCache(temporary.getRoot());
        MusicTrackCache.Entry restored=restarted.read(playlist);
        assertNotNull(restored);assertEquals(track().title,restored.tracks.get(0).title);assertEquals(track().headers,restored.tracks.get(0).headers);
        assertNull(restarted.read(list("other-source",playlist.url)));
        assertNull(restarted.read(list("source","https://example.invalid/new-address")));
        try{restored.tracks.clear();fail("immutable snapshot");}catch(UnsupportedOperationException expected){}
    }
    @Test public void staleAndClockChangesTriggerRefreshWithoutDiscardingTheList() throws Exception {
        MusicPlaylist p=list("source","https://example.invalid/list");
        MusicTrackCache cache=new MusicTrackCache(temporary.getRoot());
        cache.put(p,Arrays.asList(track()),1000);
        MusicTrackCache.Entry e=cache.read(p);
        assertTrue(e.fresh(1000));assertFalse(e.fresh(999));assertFalse(e.fresh(1000+MusicTrackCache.FRESH_MS));
        cache.put(p,Collections.emptyList(),9000000);
        assertEquals(1000,new MusicTrackCache(temporary.getRoot()).read(p).savedAt);
        MusicBrowse pending=MusicBrowse.empty().open(p,e.tracks);
        MusicBrowse failed=pending.complete(pending.generation,Collections.emptyList());
        assertEquals(1,failed.tracks.size());assertFalse(failed.loading);assertTrue(failed.message.contains("缓存"));
        MusicBrowse switched=pending.open(list("source","https://example.invalid/other"));
        assertSame(switched,switched.cached(pending.generation,e.tracks));
        assertSame(switched,switched.complete(pending.generation,e.tracks));
    }
    @Test public void corruptionIsRecoverableAndDiskCacheIsBounded() throws Exception {
        MusicTrackCache cache=new MusicTrackCache(temporary.getRoot());
        MusicPlaylist p=list("source","https://example.invalid/list");
        cache.put(p,Arrays.asList(track()),1000);
        java.io.File directory=new java.io.File(temporary.getRoot(),"music-tracks");
        Files.write(directory.listFiles()[0].toPath(),"broken-json".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertNull(new MusicTrackCache(temporary.getRoot()).read(p));
        for(int i=0;i<35;i++)cache.put(list("source","https://example.invalid/"+i),Arrays.asList(track()),2000+i);
        assertTrue(directory.listFiles().length<=24);
    }
}
