package tv.wanban.core.hall;
import org.junit.Test;
import static org.junit.Assert.*;
public class MarketNewsFocusTest {
    @Test public void remoteAndPointerReachNewsBetweenToolsAndCards(){
        for(boolean tv:new boolean[]{true,false}){
            HostLayout grid=new HostLayout(tv?1920:844,tv?1080:390,1,0,0,0,0,tv,1,true);
            HallModel hall=new HallModel("");hall.setMarketLayout(grid);hall.setTab(HallModel.TAB_MARKET);hall.newsVisible=true;
            hall.setMarketTabs(new String[]{"下载与更新","更多","小应用动态"},0);
            hall.setMarketSections(new String[]{"a","b"},new String[]{"游戏"},new int[]{2},false);
            int[] fired={-1};HallFocusModel focus=new HallFocusModel(hall,new AdaptiveHallTest.Host(hall){
                public int sourceTabCount(){return 3;}
                public boolean activateSourceTab(int i){fired[0]=i;return true;}
            });
            assertTrue(hall.section(0).titleY>=grid.news().y+grid.news().h+(tv?30:10));
            focus.focus(HallFocusModel.TOP_ITEM_COUNT);focus.move(0,1);
            assertTrue(hall.sourceTabFocused());assertEquals(2,hall.focusedSourceTab());
            int news=focus.focus();assertEquals(news,focus.hit(grid.news().cx(),grid.news().cy()));
            focus.activate(news);assertEquals(2,fired[0]);
            focus.move(0,1);assertFalse(hall.sourceTabFocused());assertEquals(0,hall.cardIndex());
            focus.move(0,-1);assertEquals(news,focus.focus());focus.move(0,-1);assertTrue(hall.sourceButtonFocused());
        }
    }
}
