package tv.wanban.core.hall;

import org.junit.Test;
import java.util.*;
import tv.wanban.sdk.*;
import tv.wanban.core.input.*;
import tv.wanban.service.market.*;
import static org.junit.Assert.*;

public class UiV21BTest {
    private ContentInfo info(String fields) throws Exception { return new ContentInfo(MiniJson.parseObject("{"+fields+"}"), null); }
    private DetailPresentation data(int mask) throws Exception {
        return new DetailPresentation("测试内容", info("\"type\":\"game\",\"kind\":\"DEX\",\"releaseNotes\":\"新版改动\",\"version\":\"2\""),
                info("\"releaseNotes\":\"已装说明\",\"version\":\"1\""), "1", "2", (mask&1)!=0,
                (mask&2)!=0, (mask&4)!=0, 42, (mask&8)!=0, (mask&1)!=0, (mask&16)!=0, (mask&32)!=0, "");
    }
    @Test public void resumeTakesPriorityOverUpdateAndNeverOffersAnUninstalledSession() throws Exception {
        DetailPresentation resumable = data(1|2|8|16);
        assertEquals("继续游戏",resumable.label(DetailPage.CELL_PRIMARY,false));
        assertTrue(resumable.status().contains("可用更新"));
        assertFalse(contains(resumable.actions(false),DetailPage.CELL_OPEN));
        assertTrue(contains(resumable.actions(true),DetailPresentation.RESTART));
        assertTrue(contains(resumable.actions(true),DetailPage.CELL_OPEN));
        assertEquals("已装说明",resumable.installedInfo.releaseNotes);
        assertTrue(contains(resumable.actions(true),DetailPresentation.CURRENT_NOTES));
        assertFalse(data(8).resumable);
        assertEquals("下载并开始",data(0).label(DetailPage.CELL_PRIMARY,false));
        assertEquals("下载更新",data(3).label(DetailPage.CELL_PRIMARY,false));
        assertEquals("后台下载",data(4).label(DetailPage.CELL_PRIMARY,false));
        assertEquals("进入旧版",data(7).label(DetailPage.CELL_OPEN,false));
    }
    private boolean contains(int[] values,int value) { for(int v:values)if(v==value)return true;return false; }
    @Test public void everyStateHasNonOverlappingReachableButtonsOnTelevisionAndPhones() throws Exception {
        for (int mask=0;mask<64;mask++) for(boolean more:new boolean[]{false,true}) {
            DetailPresentation d=data(mask);
            for(int[] window:new int[][]{{1280,720},{844,390},{812,375},{800,360}}) {
                boolean tv=window[0]==1280;
                DetailLayout g=new DetailLayout(window[0],window[1],tv,d.actions(more),more?0:4);
                for(Map.Entry<Integer,HostLayout.Box> entry:g.boxes.entrySet()) {
                    HostLayout.Box b=entry.getValue();
                    assertTrue(b.x>=0&&b.y>=0&&b.x+b.w<=g.width+.01&&b.y+b.h<=g.height+.01);
                    assertTrue(b.w>=48&&b.h>=48);
                    assertEquals((int)entry.getKey(),g.hit(b.cx(),b.cy()));
                    for(HostLayout.Box other:g.boxes.values()) if(b!=other)
                        assertTrue(b.x+b.w<=other.x||other.x+other.w<=b.x||b.y+b.h<=other.y||other.y+other.h<=b.y);
                }
                Set<Integer> seen=new HashSet<>();ArrayDeque<Integer> queue=new ArrayDeque<>();queue.add(DetailPage.CELL_PRIMARY);
                while(!queue.isEmpty()) {int n=queue.remove();if(!seen.add(n))continue;
                    for(int[] dir:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})queue.add(g.move(n,dir[0],dir[1]));}
                assertEquals(g.boxes.keySet(),seen);
            }
        }
    }
    @Test public void contentAndGameCoordinateSpacesRemainIndependent() {
        SurfaceLayout g=new SurfaceLayout();
        for(int left:new int[]{0,96}) {
            g.resize(2532,1170,3,left,18,96-left,48,false);
            assertEquals((2532-96)/3f,g.width,.01);
            assertEquals((1170-66)/3f,g.height,.01);
            assertEquals(210,g.space.x(g.space.left+210*g.space.scale),.01);
            assertEquals(130,g.space.y(g.space.top+130*g.space.scale),.01);
            assertFalse(g.inside(g.space.x(left-1),10));
        }
        tv.wanban.core.ui.GameViewport game=new tv.wanban.core.ui.GameViewport();game.resize(2532,1170);
        assertEquals(1170/720f,game.scale,.01);assertTrue(game.left>0);
    }
    @Test public void helpKeepsDirectionalActionsAndUsesDeclaredBindings() {
        InputSpec input=InputSpec.builder("test").actions("move.up","move.left","confirm")
                .label("move.up","破阵").label("move.left","选择兵种").label("confirm","召唤")
                .build();
        List<ContentHelp.Row> rows=ContentHelp.rows(input,DeviceProfile.GAMEPAD);
        assertEquals(3,rows.size());assertEquals("↑",rows.get(0).key);assertEquals("破阵",rows.get(0).label);
        assertEquals("A",rows.get(2).key);assertEquals("Enter",ContentHelp.rows(input,DeviceProfile.KEYBOARD).get(2).key);
        assertTrue(ContentHelp.text(ContentInfo.EMPTY,input).contains("破阵"));
        assertTrue(ContentHelp.rows(null,DeviceProfile.REMOTE).isEmpty());
    }
    @Test public void pauseReservesOneHelpSlotAndPagesSixPositionsKeepingStableActionIds() {
        PauseDialog menu=new PauseDialog();menu.setSurface(844,390,false);menu.open();menu.setHelpAvailable(true);
        PauseAction[] actions=new PauseAction[7];for(int i=0;i<actions.length;i++)actions[i]=new PauseAction("id"+i,"操作"+i,i!=2);
        menu.setActions(actions,6);assertEquals(2,menu.pages());assertEquals(2,menu.columns());
        menu.move(0,-1);assertEquals(PauseDialog.CELL_FRESH_EXIT,menu.selected());
        menu.move(0,1);menu.move(-1,0);assertEquals(PauseDialog.CELL_CONTINUE,menu.selected());
        menu.setResumeSupported(true);menu.move(-1,0);assertEquals(PauseDialog.CELL_SAVE_EXIT,menu.selected());
        menu.select(PauseDialog.HOST_HELP);assertEquals(PauseDialog.RESULT_HELP,menu.activate());
        menu.select(PauseDialog.APP_BASE+6);assertEquals(1,menu.page());assertEquals("id6",menu.actionId(menu.activate()));
        menu.setActions(new PauseAction[]{actions[6]},1);assertEquals(PauseDialog.APP_BASE,menu.selected());assertEquals(0,menu.page());
        menu.setActions(new PauseAction[0],4);assertEquals(PauseDialog.CELL_CONTINUE,menu.selected());
    }
    @Test public void readerScrollsToBothEndsAndClosesWithoutActivatingUnderlyingPause() {
        PauseDialog menu=new PauseDialog();menu.setSurface(800,360,false);menu.open();
        ContentReader reader=new ContentReader(()->{});reader.layout(800,360,false);
        reader.open("说明","独立长文样例",String.join("\n",Collections.nCopies(150,"正文与特殊规则")),Collections.emptyList(),"遥控器");
        assertTrue(reader.limit()>0);
        for(int i=0;i<3000;i++)reader.scroll(1);assertEquals(reader.limit(),reader.first());
        for(int i=0;i<3000;i++)reader.scroll(-1);assertEquals(0,reader.first());
        InputRouter router=new InputRouter();router.route(InputEvent.key(InputActions.CANCEL,InputEvent.DOWN,DeviceProfile.REMOTE,5),reader);
        assertFalse(reader.visible());assertTrue(menu.visible());assertEquals(PauseDialog.CELL_CONTINUE,menu.selected());
    }
    @Test public void removedOrReplacedRomAndEmptySnapshotInvalidateTheResumeMarker() throws Exception {
        java.nio.file.Path dir=java.nio.file.Files.createTempDirectory("wanban-session");
        java.io.File rom=dir.resolve("rom.nes").toFile(),state=dir.resolve("snapshot.sav").toFile();
        try {
            java.nio.file.Files.write(rom.toPath(),new byte[]{1,2,3});java.nio.file.Files.write(state.toPath(),new byte[]{9});
            long length=rom.length(),modified=rom.lastModified();
            assertTrue(tv.wanban.service.nes.NesGameModule.savedSessionValid("fc.a","fc.a",state,rom,length,modified));
            assertFalse(tv.wanban.service.nes.NesGameModule.savedSessionValid("fc.b","fc.a",state,rom,length,modified));
            java.nio.file.Files.write(rom.toPath(),new byte[]{4,5});
            assertFalse(tv.wanban.service.nes.NesGameModule.savedSessionValid("fc.a","fc.a",state,rom,length,modified));
            java.nio.file.Files.write(state.toPath(),new byte[0]);
            assertFalse(tv.wanban.service.nes.NesGameModule.savedSessionValid("fc.a","fc.a",state,null,0,0));
        } finally {java.nio.file.Files.deleteIfExists(rom.toPath());java.nio.file.Files.deleteIfExists(state.toPath());java.nio.file.Files.delete(dir);}
    }
    @Test public void delayedArtworkCompletionsAreDroppedAfterIdOrVersionChangesAndClosing() {
        ArtworkSelection gate=new ArtworkSelection();int[] applied={0};
        gate.select("a","1");String old=ArtworkSelection.ticket("a","1");
        Runnable completion=()->{if(gate.accepts(old))applied[0]++;};
        gate.select("b","1");completion.run();assertEquals(0,applied[0]);
        gate.select("a","2");completion.run();assertEquals(0,applied[0]);
        gate.select("a","1");completion.run();assertEquals(1,applied[0]);
        gate.select(null,"");completion.run();assertEquals(1,applied[0]);
    }
}
