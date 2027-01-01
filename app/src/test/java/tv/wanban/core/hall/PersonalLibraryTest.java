package tv.wanban.core.hall;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.service.market.ContentInfo;

public class PersonalLibraryTest {
    private static final String GAME="tv.wanban.sample", WEB="tv.wanban.web.sample";
    private GameMetadata metadata(String id,String kind,String name){
        return new GameMetadata(id,kind,name,"游",GameMetadata.DEV_REMOTE,GameMetadata.LAYOUT_IMMERSIVE,
                GameMetadata.NEED_CONFIRM,null,GameMetadata.pad(GameMetadata.PAD_CONFIRM,"确认"));
    }
    @Test public void favoriteDownloadUninstallAndUnfavoriteKeepSeparateOwnership(){
        PersonalLibrary library=new PersonalLibrary("","");
        List<String> registered=Arrays.asList(GAME,WEB),favorites=new ArrayList<>();Set<String> installed=new HashSet<>();
        assertEquals(0,library.mineIds(registered,favorites,installed::contains,WEB::equals).length);
        favorites.add(GAME);
        assertArrayEquals(new String[]{GAME},library.mineIds(registered,favorites,installed::contains,WEB::equals));
        installed.add(GAME);favorites.clear();
        assertArrayEquals(new String[]{GAME},library.mineIds(registered,favorites,installed::contains,WEB::equals));
        favorites.add(GAME);installed.clear();
        assertArrayEquals(new String[]{GAME},library.mineIds(Collections.emptyList(),favorites,installed::contains,WEB::equals));
        favorites.clear();assertEquals(0,library.mineIds(registered,favorites,installed::contains,WEB::equals).length);
    }
    @Test public void onlineWebMustBeAddedAndCanBeRemovedWithoutReturningAfterRestart(){
        PersonalLibrary library=new PersonalLibrary("","");List<String> ids=Arrays.asList(WEB);
        assertEquals(0,library.mineIds(ids,Collections.emptyList(),id->false,WEB::equals).length);
        library.addWeb(WEB);library.remember(metadata(WEB,GameMetadata.KIND_WEB,"网页"),ContentInfo.EMPTY);
        library.retain(Collections.emptyList());
        PersonalLibrary restored=new PersonalLibrary(library.addedIds(),library.encode());
        assertNotNull(restored.snapshot(WEB));assertArrayEquals(new String[]{WEB},restored.mineIds(ids,Collections.emptyList(),id->false,WEB::equals));
        restored.removeWeb(WEB);restored.retain(Collections.emptyList());
        assertNull(restored.snapshot(WEB));assertFalse(new PersonalLibrary(restored.addedIds(),restored.encode()).added(WEB));
    }
    @Test public void sourceRemovalKeepsDisplaySnapshotUntilFavoriteIsCancelled(){
        PersonalLibrary library=new PersonalLibrary("","");
        library.remember(metadata(GAME,GameMetadata.KIND_APP,"中文 游戏%\t\n"),ContentInfo.EMPTY);
        PersonalLibrary restored=new PersonalLibrary("",library.encode());
        assertEquals("中文 游戏%\t\n",restored.snapshot(GAME).name);
        assertArrayEquals(new String[]{GAME},restored.mineIds(Collections.emptyList(),Arrays.asList(GAME),id->false,id->false));
        restored.retain(Collections.emptyList());assertNull(restored.snapshot(GAME));
    }
    @Test public void retirementRemovesOnlyH5AndKeepsJavaAndOtherOldFavorites(){
        HallModel hall=new HallModel(PersonalLibrary.RETIRED_H5+",tv.wanban.rhythmcatch,"+WEB);
        assertEquals("tv.wanban.rhythmcatch,"+WEB,hall.persist());
        RecentPlays recent=RecentPlays.fromStored(PersonalLibrary.RETIRED_H5+"|2|1;tv.wanban.rhythmcatch|1|3");
        recent.remove(PersonalLibrary.RETIRED_H5);assertNotNull(recent.find("tv.wanban.rhythmcatch"));
        PersonalLibrary library=new PersonalLibrary(PersonalLibrary.RETIRED_H5+","+WEB,"");
        assertEquals(WEB,library.addedIds());assertTrue(new HallModel(null).favorites().isEmpty());
    }
    @Test public void favoritesRemainFirstAndDuplicateSourceIdsDoNotDuplicateCards(){
        PersonalLibrary library=new PersonalLibrary("","");
        assertArrayEquals(new String[]{"b","a"},library.mineIds(Arrays.asList("a","b","a"),Arrays.asList("b","b"),id->true,id->false));
    }
    @Test public void unavailableDetailsOfferCancelFavoriteWithoutDeadDownloadAction(){
        DetailPresentation detail=new DetailPresentation("来源关闭",ContentInfo.EMPTY,ContentInfo.EMPTY,"","",false,false,false,0,false,false,false,false,"");
        detail.unavailable=true;
        assertArrayEquals(new int[]{DetailPage.CELL_FAVORITE},detail.actions(false));
        assertEquals("取消收藏",detail.label(DetailPage.CELL_FAVORITE,true));
        DetailLayout layout=new DetailLayout(800,360,false,detail.actions(false),0);
        assertNotNull(layout.boxes.get(DetailPage.CELL_FAVORITE));assertTrue(detail.status().contains("来源不可用"));
    }
    @Test public void onlineDetailsUseAddAndRemoveLanguage(){
        DetailPresentation detail=new DetailPresentation("网页",ContentInfo.EMPTY,ContentInfo.EMPTY,"","",false,false,false,0,false,false,false,false,"");
        detail.web=true;assertEquals("添加到我的",detail.label(DetailPage.CELL_PRIMARY,false));
        assertEquals("从我的移除",detail.label(DetailPage.CELL_REMOVE,false));assertTrue(detail.status().contains("需要联网"));
    }
}
