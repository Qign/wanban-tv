package tv.wanban.core.hall;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import tv.wanban.core.ui.CompanionLayout;
import tv.wanban.core.ui.CompanionSurface;
import tv.wanban.service.music.*;
import static org.junit.Assert.*;

public class UiV21DTest {
    @Test public void televisionHeaderTargetsMatchAcrossHallAndSettingsAtEveryOutputSize(){
        CompanionSurface settings=new CompanionSurface();settings.begin("settings-general",1280,720,true,true);
        settings.nav.add(new CompanionSurface.Row(0,"通用",""));
        for(int[] size:new int[][]{{1920,1080},{1280,720},{3840,2160}}){
            HostLayout hall=new HostLayout(size[0],size[1],1,0,0,0,0,true,1);
            HostLayout.Box[] boxes={hall.tabs[0],hall.tabs[1],hall.tabs[2],hall.musicSmall,hall.search};
            for(int i=0;i<boxes.length;i++){
                HostLayout.Box a=boxes[i];CompanionLayout.Box b=settings.header(i);
                assertEquals(a.x,b.x*1.5f,.001f);assertEquals(a.y,b.y*1.5f,.001f);
                assertEquals(a.w,b.w*1.5f,.001f);assertEquals(a.h,b.h*1.5f,.001f);
                assertEquals(CompanionSurface.HEADER+i,settings.hit(a.cx()/1.5f,a.cy()/1.5f));
                assertEquals(a.cx(),hall.x(hall.left+a.cx()*hall.scale),.001f);
                for(int j=0;j<boxes.length;j++)if(i!=j)assertFalse(boxes[j].hit(a.cx(),a.cy()));
            }
            for(int i=0;i<3;i++){
                CompanionLayout.Box p=tv.wanban.core.ui.TvHeader.pill(i);
                assertTrue(boxes[i].hit(p.x,p.y));assertTrue(boxes[i].hit(p.x+p.w-.01f,p.y+p.h-.01f));
            }
            assertTrue(hall.tabs[2].x+hall.tabs[2].w<hall.music.x);
            assertTrue(hall.music.x+hall.music.w<hall.search.x);
        }
        assertEquals(456,tv.wanban.core.ui.TvHeader.NAV.w,0);
        assertEquals(56,tv.wanban.core.ui.TvHeader.pill(0).h,0);
        assertEquals(8,tv.wanban.core.ui.TvHeader.pill(0).y-tv.wanban.core.ui.TvHeader.NAV.y,0);
    }
    @Test public void sourceControlsStayPinnedWhileTheDirectoryScrolls(){
        for(boolean tv:new boolean[]{true,false}){
            CompanionSurface s=new CompanionSurface();s.begin("settings-sources",tv?1280:776,tv?720:344,tv,true);
            s.sourcePage("独立源样例",true);
            for(int i=0;i<3;i++)s.place(100+i,"源类型",i==0,s.sourceTab(i));
            for(int i=0;i<2;i++)s.place(110+i,"操作",false,s.sourceAction(i));
            s.place(150,"移除",false,s.sourceDelete());
            for(int i=0;i<40;i++)s.row(200+i,"源 "+i,"");
            for(int i=0;i<3;i++){CompanionLayout.Box b=s.sourceTab(i);assertEquals(100+i,s.hit(b.x+b.w/2,b.y+b.h/2));}
            CompanionLayout.Box action=s.sourceAction(0),remove=s.sourceDelete();
            assertTrue(action.y+action.h<=s.layout.top+(tv?160:116));
            s.pointer(s.layout.width-80,s.layout.height-120);s.scroll(100000);
            assertEquals(110,s.hit(action.x+20,action.y+20));assertEquals(150,s.hit(remove.x+20,remove.y+20));
            assertEquals(239,s.hit(s.layout.width-s.layout.margin-10,s.layout.bottom-(tv?72:56)-10));
        }
    }
    @Test public void tvSourceFormControlsFitAndNeverOverlap(){
        tv.wanban.core.ui.SourceFormLayout f=new tv.wanban.core.ui.SourceFormLayout(1280,720);
        List<CompanionLayout.Box> boxes=new ArrayList<>(Arrays.asList(f.name,f.url,f.qr,f.cancel,f.confirm));boxes.addAll(Arrays.asList(f.tabs));
        for(CompanionLayout.Box a:boxes){
            assertTrue(a.x>=f.panel.x&&a.y>=f.panel.y&&a.x+a.w<=f.panel.x+f.panel.w+.01f&&a.y+a.h<=f.panel.y+f.panel.h);
            for(CompanionLayout.Box b:boxes)if(a!=b)assertFalse(b.hit(a.x+a.w/2,a.y+a.h/2));
        }
    }
    private MusicTrack track(int i){return new MusicTrack("fixture","独立条目 "+i,"https://example.invalid/"+i,MusicTrack.DIRECT,"");}
    private MusicPlaylist playlist(int i){return new MusicPlaylist("list-"+i,"fixture","歌单 "+i,"","https://example.invalid/list/"+i,MusicPlaylist.KIND_M3U);}
    private MusicLibrary library(int count){
        List<MusicPlaylist> list=new ArrayList<>();for(int i=0;i<count;i++)list.add(playlist(i));
        return new MusicLibrary(list,0,false,"fixture","独立样例");
    }
    private MusicQueue queue(){MusicQueue q=new MusicQueue();q.playQueue(Arrays.asList(track(0),track(1),track(2)),1);q.onPrepared();return q;}

    @Test public void settingsRowsRevealLastActionAcrossTvAndPhoneWindows(){
        for(float[] size:new float[][]{{1280,720},{844,390},{788,375},{776,360}}){
            CompanionLayout l=new CompanionLayout(size[0],size[1],size[0]==1280,true);
            assertTrue(l.row>=48);assertTrue(l.rightWidth>=300);
            assertTrue(l.nav(0,0).x+l.leftWidth<l.rightX);
            float scroll=l.reveal(35,0,36);
            CompanionLayout.Box last=l.row(35,scroll);
            assertTrue(last.y>=l.top);assertTrue(last.y+last.h<=l.bottom+.01f);
            assertTrue(last.hit(last.x+last.w/2,last.y+last.h/2));
            assertFalse(last.hit(last.x+last.w,last.y+2));
            assertEquals(0,l.reveal(0,scroll,36),.01f);
        }
    }
    @Test public void independentPaneScrollDoesNotMoveOtherPane(){
        CompanionSurface s=new CompanionSurface();s.begin("settings",800,360,false,true);
        for(int i=0;i<4;i++)s.nav.add(new CompanionSurface.Row(i,"分类",""));
        for(int i=0;i<30;i++)s.row(10+i,"行 "+i,"");
        CompanionLayout l=s.layout;
        s.pointer(l.rightX+1,l.top+2);s.scroll(500);
        assertEquals(0,s.hit(l.margin+20,l.top+20));
        assertTrue(s.hit(l.rightX+20,l.top+26)>10);
        s.pointer(l.margin+20,l.top+20);s.scroll(500);
        assertEquals(0,s.hit(l.margin+20,l.top+20));
        assertEquals(-1,s.hit(-1,150));assertEquals(-1,s.hit(800,150));
    }
    @Test public void disabledRowsCannotConsumeClicksAndBackHasItsOwnTarget(){
        CompanionSurface s=new CompanionSurface();s.begin("plugin",800,360,false,false);
        s.row(0,"未开放","","",false,false);
        assertEquals(-1,s.hit(s.layout.rightX+15,s.layout.top+15));
        assertEquals(CompanionSurface.BACK,s.hit(s.layout.back.x+10,s.layout.back.y+10));
        assertEquals(-1,s.hit(s.layout.rightX+5,s.layout.top-6));
    }
    @Test public void everyMusicControlAndVisibleRowHasOneTouchTarget(){
        for(float[] size:new float[][]{{1280,720},{844,390},{788,375},{776,360}}){
            boolean tv=size[0]==1280;MusicPanelLayout l=new MusicPanelLayout(size[0],size[1],tv);
            MusicPanel panel=new MusicPanel();panel.configureSurface(size[0],size[1],tv);panel.open(queue().snapshot(),library(30));
            int[] order=tv?new int[]{2,0,3,1,4}:new int[]{0,1,2,3,4};
            for(int i=0;i<5;i++){
                CompanionLayout.Box b=l.controls[i];assertTrue(b.h>=43);if(!tv)assertTrue(b.w>=48);
                assertEquals(order[i],panel.buttonAt(b.x+b.w/2,b.y+b.h/2));
            }
            for(int i=0;i<l.visibleRows;i++){
                CompanionLayout.Box b=l.row(i);assertEquals(i,panel.playlistAt(b.x+b.w/2,b.y+b.h/2));
                assertTrue(b.y+b.h<=size[1]-15);
            }
            assertEquals(panel.sourceButtonIndex(),panel.specialAt(l.source.x+5,l.source.y+5));
            assertEquals(panel.manageButtonIndex(),panel.specialAt(l.manage.x+5,l.manage.y+5));
        }
    }
    @Test public void playUpOnceReachesSourceThenRightReachesSettings(){
        MusicPanel p=new MusicPanel();p.configureSurface(1280,720,true);p.open(queue().snapshot(),library(4));
        p.focus(MusicBar.ACTION_TOGGLE);assertTrue(p.move(0,-1));assertEquals(MusicPanel.ZONE_SOURCE,p.zone());
        assertTrue(p.move(1,0));assertEquals(MusicPanel.ZONE_MANAGE,p.zone());
        assertTrue(p.move(1,0));assertEquals(MusicPanel.ZONE_PLAYLISTS,p.zone());
    }
    @Test public void phoneControlStripUsesHorizontalFocusAndUpReturnsToSources(){
        MusicPanel p=new MusicPanel();p.configureSurface(844,390,false);p.open(queue().snapshot(),library(4));
        p.focus(MusicBar.ACTION_TOGGLE);p.move(-1,0);assertEquals(MusicBar.ACTION_FAV,p.selected());
        p.move(1,0);assertEquals(MusicBar.ACTION_TOGGLE,p.selected());
        p.move(0,-1);assertEquals(MusicPanel.ZONE_SOURCE,p.zone());
    }
    @Test public void loadingPlaybackNeverFocusesDisabledPlayControl(){
        MusicQueue q=new MusicQueue();q.playQueue(Arrays.asList(track(0)),0);
        MusicPanel p=new MusicPanel();p.configureSurface(1280,720,true);p.open(q.snapshot(),library(2));
        p.focusIndex(p.sourceButtonIndex());p.move(0,1);
        assertEquals(MusicPanel.ZONE_BAR,p.zone());assertTrue(p.actionEnabled(p.selected()));
    }
    @Test public void browsingTracksKeepsQueueAndPlayingMarkerSeparateFromFocus(){
        MusicQueue q=queue();MusicPanel p=new MusicPanel();MusicLibrary lib=library(20);
        p.configureSurface(800,360,false);p.open(q.snapshot(),lib);p.focusPlaylist(10);
        int saved=p.firstVisibleRow();p.openTracks(playlist(10));
        MusicBrowse pending=MusicBrowse.empty().open(playlist(10));
        MusicBrowse loaded=pending.complete(pending.generation,Arrays.asList(track(0),track(1),track(2)));
        p.browseState(loaded,track(1).key());p.focusPlaylist(2);
        assertEquals(2,p.activatePlaylist());assertTrue(p.rowPlaying(1));assertFalse(p.rowPlaying(2));
        assertEquals(1,q.index());assertEquals(MusicQueue.State.PLAYING,q.state());
        p.showSources();assertTrue(p.backToPlaylists());assertTrue(p.tracksVisible());
        assertTrue(p.backToPlaylists());assertFalse(p.tracksVisible());
        assertEquals(10,p.playlistSelected());assertEquals(saved,p.firstVisibleRow());
    }
    @Test public void browseGenerationsRejectLateResultAfterSwitchOrCancellation(){
        MusicBrowse first=MusicBrowse.empty().open(playlist(0));
        MusicBrowse second=first.open(playlist(1));
        assertSame(second,second.complete(first.generation,Arrays.asList(track(0))));
        MusicBrowse canceled=second.cancel();
        assertSame(canceled,canceled.complete(second.generation,Arrays.asList(track(1))));
        assertEquals("",canceled.playlistId);assertTrue(canceled.tracks.isEmpty());
    }
    @Test public void failedBrowseCanRetryAndSnapshotsAreImmutable(){
        MusicBrowse pending=MusicBrowse.empty().open(playlist(0));
        MusicBrowse failed=pending.complete(pending.generation,Collections.emptyList());
        assertFalse(failed.loading);assertFalse(failed.message.isEmpty());
        MusicBrowse retry=failed.open(playlist(0));List<MusicTrack> tracks=new ArrayList<>(Arrays.asList(track(0)));
        MusicBrowse ready=retry.complete(retry.generation,tracks);tracks.clear();
        assertEquals(1,ready.tracks.size());assertTrue(ready.message.isEmpty());
        try{ready.tracks.clear();fail("snapshot must be immutable");}catch(UnsupportedOperationException expected){}
    }
    @Test public void touchScrollSurvivesPlaybackSnapshotRefresh(){
        MusicPanel p=new MusicPanel();MusicQueue q=queue();MusicLibrary lib=library(40);
        p.configureSurface(800,360,false);p.open(q.snapshot(),lib);
        p.scroll(100);p.scroll(100);int before=p.firstVisibleRow();assertTrue(before>0);
        q.pause();p.update(q.snapshot(),lib);assertEquals(before,p.firstVisibleRow());
        p.focusPlaylist(39);assertTrue(p.firstVisibleRow()>before);
    }
    @Test public void onlyExplicitTrackActivationRequestsPlayback(){
        MusicPanel p=new MusicPanel();p.open(queue().snapshot(),library(3));p.openTracks(playlist(0));
        MusicBrowse pending=MusicBrowse.empty().open(playlist(0));p.browseState(pending.complete(pending.generation,Arrays.asList(track(0),track(1))),track(1).key());
        final int[] activated={-1};
        MusicPanelFocus f=new MusicPanelFocus(p,new MusicPanelFocus.Host(){
            public void activateMusicAction(int action){fail();}public void activatePlaylist(int index){fail();}
            public void activateTrack(int index){activated[0]=index;}public void dismissMusicPanel(){}public void changed(){}
        });
        f.focus(0);assertEquals(-1,activated[0]);assertTrue(f.activate(0));assertEquals(0,activated[0]);
        assertTrue(f.back());assertFalse(p.tracksVisible());
    }
}
