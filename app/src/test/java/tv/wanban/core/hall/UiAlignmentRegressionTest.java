package tv.wanban.core.hall;

import org.junit.Test;
import java.util.*;
import java.lang.reflect.Method;
import tv.wanban.sdk.PauseAction;
import tv.wanban.service.market.ContentInfo;
import static org.junit.Assert.*;

public class UiAlignmentRegressionTest {
    @Test public void targetPackageSizeCoversUnknownSmallAndLargeDownloads() {
        DetailPresentation p=new DetailPresentation("测试",ContentInfo.EMPTY,ContentInfo.EMPTY,"1","2",true,true,false,0,false,true,false,false,"");
        assertEquals("大小未知",p.packageSizeText());
        p.packageSize=11674;assertEquals("11.4 KB",p.packageSizeText());
        p.packageSize=1024L*1024*3;assertEquals("3.0 MB",p.packageSizeText());
        p.packageSize=1024L*1024*1024*2;assertEquals("2.0 GB",p.packageSizeText());
    }
    @Test public void groupedSearchCanReachAndHitEveryMixedResultAfterScrolling() {
        for(int[] size:new int[][]{{1280,720},{844,390},{812,375},{752,360}})for(int local:new int[]{0,1,7}){
            SearchSurface layout=new SearchSurface(size[0],size[1],size[0]==1280).groups(local);
            int total=local+37;Set<Integer> seen=new HashSet<>();ArrayDeque<Integer> pending=new ArrayDeque<>();pending.add(0);
            while(!pending.isEmpty()){int i=pending.remove();if(!seen.add(i))continue;
                float scroll=layout.reveal(i,0,total);HostLayout.Box b=layout.result(i,scroll);
                assertEquals(i,layout.resultAt(b.cx(),b.cy(),total,scroll));
                for(int[] d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})pending.add(layout.moved(i,d[0],d[1],total));
            }
            assertEquals(total,seen.size());
        }
    }
    @Test public void taskInlineFocusStaysWithItsKeyWhenTasksReorderAndFilterChanges() {
        int[] calls={0};ContentListPanel panel=new ContentListPanel(()->{},()->{});panel.layout(800,360,false);
        ContentListPanel.Item a=new ContentListPanel.Item("a","下载","",null),b=new ContentListPanel.Item("b","更新","",null);
        a.group=1;b.group=2;b.runPrimary=()->calls[0]++;b.runSecondary=()->calls[0]+=10;
        panel.open("下载与更新","",Arrays.asList(a,b));panel.focus(9); // B primary: n + 5 + row * 2
        panel.update(Arrays.asList(b,a));assertEquals(7,panel.focus());panel.activate(panel.focus());assertEquals(1,calls[0]);
        panel.move(1,0);panel.activate(panel.focus());assertEquals(11,calls[0]);
        panel.activate(5); // 可更新: n + 3
        assertEquals(8,panel.count());panel.focus(0);panel.move(1,0);panel.activate(panel.focus());assertEquals(12,calls[0]);
        panel.update(Collections.singletonList(a));assertEquals(6,panel.count());assertTrue(panel.focus()<panel.count());
    }
    @Test public void marketFailureActionsHaveDistinctReachableFocusOnBothDevices() {
        for(boolean tv:new boolean[]{true,false}){
            HallModel hall=new HallModel("");HostLayout g=new HostLayout(tv?1920:800,tv?1080:360,1,0,0,0,0,tv,1,true);
            hall.setMarketLayout(g);hall.setTab(HallModel.TAB_MARKET);hall.setMarketTabs(new String[]{"检查","任务","新","更新","全部","报告"},0);
            hall.setMarketSections(new String[0],new String[0],new int[0],false);int[] outcomes={0,0};
            HallFocusModel focus=new HallFocusModel(hall,new AdaptiveHallTest.Host(hall){
                public int sourceTabCount(){return 6;}public boolean emptySecondary(){return true;}
                public void activateEmpty(){outcomes[0]++;}public void activateEmptySecondary(){outcomes[1]++;}
            });
            focus.focus(focus.hit(g.live.cx(),g.live.cy()));focus.move(0,1);if(!tv)focus.move(0,1);
            assertTrue(focus.marketFocused());assertFalse(hall.sourceButtonFocused());
            assertEquals(focus.focus(),focus.hit(g.emptyPrimary(true).cx(),g.emptyPrimary(true).cy()));
            focus.activate(focus.focus());focus.move(1,0);assertTrue(focus.emptyOtherFocused());
            assertEquals(focus.focus(),focus.hit(g.emptyOther().cx(),g.emptyOther().cy()));focus.activate(focus.focus());
            assertArrayEquals(new int[]{1,1},outcomes);focus.move(-1,0);assertTrue(focus.marketFocused());
        }
    }
    private float bound(PauseDialog p,String method,int cell)throws Exception{Method m=PauseDialog.class.getDeclaredMethod(method,int.class);m.setAccessible(true);return (Float)m.invoke(p,cell);}
    @Test public void pauseHostControlsDoNotOverlapOrMoveWithAppPages()throws Exception {
        for(boolean tv:new boolean[]{true,false}){
            PauseDialog p=new PauseDialog();p.setSurface(tv?1280:752,tv?720:360,tv);p.open();p.setPad(true,true,true,true);p.setResumeSupported(true);p.setHelpAvailable(true);
            PauseAction[] apps=new PauseAction[19];for(int i=0;i<apps.length;i++)apps[i]=new PauseAction("a"+i,"操作"+i);p.setActions(apps,2);
            int[] host={PauseDialog.CELL_SOUND,PauseDialog.CELL_SAVE_EXIT,PauseDialog.CELL_CONTINUE,PauseDialog.CELL_FRESH_EXIT,PauseDialog.CELL_PHONE_PAD,PauseDialog.CELL_PAD,PauseDialog.HOST_HELP};
            Map<Integer,float[]> first=new HashMap<>();for(int id:host)first.put(id,new float[]{bound(p,"left",id),bound(p,"top",id)});
            for(int app=0;app<apps.length;app++){
                p.select(PauseDialog.APP_BASE+app);
                for(int id:host){float x=bound(p,"left",id),y=bound(p,"top",id),w=bound(p,"width",id),h=bound(p,"height",id);
                    assertEquals(first.get(id)[0],x,0);assertEquals(first.get(id)[1],y,0);assertEquals(id,p.itemAt(x+w/2,y+h/2));
                    for(int other:host)if(other!=id){float ox=bound(p,"left",other),oy=bound(p,"top",other);
                        assertTrue(id+" overlaps "+other,x+w<=ox||ox+bound(p,"width",other)<=x||y+h<=oy||oy+bound(p,"height",other)<=y);
                    }
                }
            }
        }
    }
    @Test public void repeatedSafeWindowResizeDoesNotAccumulateTopOrLeftOffsets() {
        SurfaceLayout surface=new SurfaceLayout();
        for(int cycle=0;cycle<30;cycle++){
            surface.resize(2400,1080,3,90,12,0,24,false);
            assertEquals(90,surface.space.left,0);assertEquals(12,surface.space.top,0);
            assertEquals(770,surface.width,0);assertEquals(348,surface.height,0);
            surface.resize(2400,1080,3,0,0,0,0,false);
            assertEquals(0,surface.space.left,0);assertEquals(0,surface.space.top,0);
            assertEquals(800,surface.width,0);assertEquals(360,surface.height,0);
        }
    }
}
