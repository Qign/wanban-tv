package tv.wanban.core.hall;

import org.junit.Test;
import java.util.*;
import tv.wanban.core.search.SearchModel;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.ContentInfo;
import static org.junit.Assert.*;

public class UiV21CTest {
    @Test public void marketGridMapsEveryCardAcrossSafeWindows() {
        for(int[] size:new int[][]{{1920,1080},{1280,720},{844,390},{812,375},{800,360}}) {
            boolean tv=size[0]>=1280;
            for(int left:new int[]{0,24}) {
                HostLayout g=new HostLayout(size[0],size[1],1,left,0,24-left,0,tv,1,true);
                HallModel hall=new HallModel("");hall.setMarketLayout(g);hall.setTab(HallModel.TAB_MARKET);
                String[] ids=new String[35];for(int i=0;i<ids.length;i++)ids[i]="test."+i;
                hall.setMarketSections(ids,new String[]{"游戏"},new int[]{ids.length},false);
                assertEquals(tv?6:7,hall.columns());
                for(int i=0;i<ids.length;i++) {
                    float y=hall.cardY(i),scroll=g.reveal(0,y,hall.contentHeight());
                    float rawX=g.left+(hall.cardX(i)+g.icon/2)*g.scale;
                    float rawY=g.top+(y+g.icon/2-scroll)*g.scale;
                    assertEquals(i,hall.cardAt(g.x(rawX),g.y(rawY),scroll));
                }
                assertEquals(-1,hall.cardAt(-1,10,0));
            }
        }
    }
    @Test public void toolbarControlsNeverOverlapAndHavePhoneTouchTargets() {
        for(int width:new int[]{844,812,800}) {
            HostLayout g=new HostLayout(width,360,1,24,0,0,0,false,1,true);
            List<HostLayout.Box> boxes=new ArrayList<>();boxes.add(g.filter);boxes.add(g.live);
            for(int i=0;i<2;i++)boxes.add(g.tool(i));
            for(HostLayout.Box a:boxes){assertTrue(a.w>=48);assertTrue(a.h>=48);
                for(HostLayout.Box b:boxes)if(a!=b)assertFalse(b.hit(a.cx(),a.cy()));
            }
        }
    }
    @Test public void metadataFiltersCombineWithoutUsingTagsAsCategory() {
        DiscoveryFilter.Selection s=new DiscoveryFilter.Selection();s.type="game";s.origin="source:b";s.category="策略";s.installed=3;
        assertTrue(s.matches("game","DEX","","策略",new String[]{"a","b"},true,true));
        assertFalse(s.matches("app","DEX","","策略",new String[]{"b"},true,true));
        assertFalse(s.matches("game","DEX","","未分类",new String[]{"b"},true,true));
        assertFalse(s.matches("game","DEX","","策略",new String[]{"a"},true,true));
        assertFalse(s.matches("game","DEX","","策略",new String[]{"b"},true,false));
    }
    @Test public void directTouchAndVirtualButtonsAreDistinct() {
        InputSpec touch=InputSpec.builder("touch").actions(InputActions.POINTER_DOWN).pointer("tap").build();
        InputSpec pad=InputSpec.builder("pad").actions("move.left","confirm").buttons("dpad","a").build();
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.TOUCH,0,true,null,touch));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.VIRTUAL,0,true,null,touch));
        assertFalse(DiscoveryFilter.matches(DiscoveryFilter.TOUCH,0,true,null,pad));
        assertTrue(DiscoveryFilter.matches(DiscoveryFilter.VIRTUAL,0,true,null,pad));
    }
    private static final class FilterHost implements FilterSheet.Host {
        DiscoveryFilter.Selection applied;int cancelled;
        public void apply(DiscoveryFilter.Selection s){applied=s;}
        public void dismiss(){cancelled++;}
        public void changed(){}
    }
    @Test public void cancelAndResetCannotMutateTheAppliedFilters() {
        FilterHost host=new FilterHost();FilterSheet panel=new FilterSheet(host);
        panel.layout(800,360,false);DiscoveryFilter.Selection old=new DiscoveryFilter.Selection();old.type="game";old.category="策略";
        panel.open(old,Arrays.asList("策略","益智"),Collections.emptyList(),Collections.emptyList());
        panel.activate(0);panel.activate(panel.count()-2);assertTrue(panel.draft().empty());
        assertEquals("game",old.type);assertEquals("策略",old.category);
        panel.activate(panel.count()-3);assertEquals(1,host.cancelled);assertNull(host.applied);
        panel.activate(panel.count()-1);assertTrue(host.applied.empty());assertEquals("game",old.type);
    }
    @Test public void filterFootersAndRowsFitTheSmallestPhone() {
        FilterSheet panel=new FilterSheet(new FilterHost());panel.layout(752,344,false);
        panel.open(new DiscoveryFilter.Selection(),Arrays.asList("策略","益智"),Collections.emptyList(),Collections.emptyList());
        for(int i=0;i<panel.count();i++){panel.focus(i);HostLayout.Box b=panel.box(i);assertTrue(b.x>=0&&b.y>=0&&b.x+b.w<=752&&b.y+b.h<=344);assertEquals(i,panel.hit(b.cx(),b.cy()));}
    }
    @Test public void searchKeyboardAndLastResultRemainReachableTogether() {
        for(float[] size:new float[][]{{1280,720},{844,390},{812,375},{800,360}}) {
            SearchSurface g=new SearchSurface(size[0],size[1],size[0]==1280);
            for(int i=0;i<SearchModel.KEY_COUNT;i++){HostLayout.Box b=g.key(i);assertTrue(b.w>=48&&b.h>=48);assertEquals(i,g.keyAt(b.cx(),b.cy()));assertTrue(b.y+b.h<=g.h);}
            int last=874;float scroll=g.reveal(last,0,875);HostLayout.Box b=g.result(last,scroll);
            assertEquals(last,g.resultAt(b.cx(),b.cy(),875,scroll));
            assertEquals(-1,g.resultAt(b.cx(),g.resultTop-1,875,scroll));
        }
    }
    @Test public void taskListKeepsStableFocusWhenRowsDisappear() {
        ContentListPanel panel=new ContentListPanel(()->{},()->{});panel.layout(800,360,false);
        ContentListPanel.Item a=new ContentListPanel.Item("a","A","",()->{}),b=new ContentListPanel.Item("b","B","",()->{}),c=new ContentListPanel.Item("c","C","",()->{});
        panel.open("任务","",Arrays.asList(a,b,c));panel.focus(1);panel.update(Arrays.asList(b,c));assertEquals(0,panel.focus());
        panel.update(Collections.emptyList());assertEquals(0,panel.focus());assertEquals(1,panel.count());
    }
    @Test public void verifyingHidesCancelRemoveAndOldVersionActions() {
        DetailPresentation p=new DetailPresentation("测试",ContentInfo.EMPTY,ContentInfo.EMPTY,"1.0.0","2.0.0",true,true,true,99,false,true,false,false,"");
        p.verifying=true;Set<Integer> actions=new HashSet<>();for(int id:p.actions(true))actions.add(id);
        assertFalse(actions.contains(DetailPage.CELL_CANCEL_DOWNLOAD));assertFalse(actions.contains(DetailPage.CELL_REMOVE));assertFalse(actions.contains(DetailPage.CELL_OPEN));
        assertEquals("后台安装",p.label(DetailPage.CELL_PRIMARY,false));assertTrue(p.status().contains("校验"));
    }
    @Test public void failedUpdateKeepsOldVersionAvailable() {
        DetailPresentation p=new DetailPresentation("测试",ContentInfo.EMPTY,ContentInfo.EMPTY,"1.0.0","2.0.0",true,true,false,0,false,true,false,false,"网络失败");
        boolean old=false;for(int id:p.actions(false))if(id==DetailPage.CELL_OPEN)old=true;
        assertTrue(old);assertEquals("进入旧版",p.label(DetailPage.CELL_OPEN,false));assertEquals("重试获取",p.label(DetailPage.CELL_PRIMARY,false));
    }
    @Test public void fourMarketControlsShareTouchAndDirectionalFocus() {
        for(boolean tv:new boolean[]{false,true}) {
            HostLayout g=new HostLayout(tv?1920:800,tv?1080:360,1,0,0,0,0,tv,1,true);
            HallModel hall=new HallModel("");hall.setMarketLayout(g);hall.setTab(HallModel.TAB_MARKET);
            hall.setMarketTabs(new String[]{"下载与更新","更多"},0);
            hall.setMarketSections(AdaptiveHallTest.ids(21),new String[]{"游戏"},new int[]{21},false);
            HallFocusModel focus=new HallFocusModel(hall,new AdaptiveHallTest.Host(hall){public int sourceTabCount(){return 2;}});
            HostLayout.Box[] boxes={g.live,g.filter,g.tool(0),g.tool(1)};
            focus.focus(focus.hit(boxes[0].cx(),boxes[0].cy()));
            for(int i=0;i<boxes.length;i++) {
                assertEquals(focus.hit(boxes[i].cx(),boxes[i].cy()),focus.focus());
                if(i+1<boxes.length)assertTrue(focus.move(1,0));
            }
            for(int i=boxes.length-1;i>=0;i--) {
                assertEquals(focus.hit(boxes[i].cx(),boxes[i].cy()),focus.focus());
                if(i>0)assertTrue(focus.move(-1,0));
            }
            focus.focus(focus.hit(g.tool(1).cx(),g.tool(1).cy()));assertTrue(focus.move(0,1));assertFalse(hall.sourceTabFocused());
            int nearest=Math.max(0,Math.min(hall.columns()-1,Math.round((g.tool(1).cx()-g.margin-g.icon/2)/g.pitch)));
            assertEquals(nearest,hall.cardIndex());
            focus.move(0,-1);assertEquals(focus.hit(g.tool(1).cx(),g.tool(1).cy()),focus.focus());
        }
    }
    @Test public void catalogRefreshKeepsToolFocusAndSelectedContentId() {
        HallModel hall=new HallModel("");hall.setMarketLayout(new HostLayout(800,360,1,0,0,0,0,false,1,true));hall.setTab(HallModel.TAB_MARKET);
        String[] tools={"检查","任务"};hall.setMarketTabs(tools,0);
        hall.setMarketSections(new String[]{"a","b","c"},new String[]{"游戏"},new int[]{3},false);hall.setCardIndex(1);hall.focusSourceTab(1);
        HallModel.Position saved=hall.position(0,120);
        hall.setMarketTabs(tools,0);hall.setMarketSections(new String[]{"new","a","b","c"},new String[]{"游戏"},new int[]{4},false);hall.restore(saved);
        assertTrue(hall.sourceTabFocused());assertEquals(1,hall.focusedSourceTab());assertEquals("b",hall.selectedId());
    }
    @Test public void addingTasksDoesNotMoveFocusOffReturnButton() {
        ContentListPanel panel=new ContentListPanel(()->{},()->{});panel.layout(800,360,false);
        ContentListPanel.Item a=new ContentListPanel.Item("a","A","",()->{}),b=new ContentListPanel.Item("b","B","",()->{});
        panel.open("任务","",Arrays.asList(a));panel.focus(1);panel.update(Arrays.asList(a,b));assertEquals(2,panel.focus());
    }
}
