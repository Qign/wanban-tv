package tv.wanban.arcade;

import android.graphics.Canvas;
import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.ui.GameViewport;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.apps.builtin.RemoteMiniGames;
import tv.wanban.apps.builtin.LandlordGame;
import tv.wanban.apps.builtin.MazeChaseGame;
import tv.wanban.apps.builtin.PlaneWarsGame;

/** Rules and integration regressions, using Android stubs (not hardware simulation). */
public class InputAndPointerTest {
    private Object read(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private void set(Object o,String name,Object value)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);}
    private Object call(Object o,String name,Class<?>[] types,Object...args)throws Exception{Method m=o.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(o,args);}

    @Test public void mappingsPreservePerGameShortcutsAndControllerFaceButtons(){
        assertEquals(KeyEvent.KEYCODE_SPACE,ArcadeInput.map(3,KeyEvent.KEYCODE_SPACE,false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER,ArcadeInput.map(12,KeyEvent.KEYCODE_SPACE,false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER,ArcadeInput.map(9,KeyEvent.KEYCODE_DPAD_UP,false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER,ArcadeInput.map(2,KeyEvent.KEYCODE_J,false));
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT,ArcadeInput.map(1,KeyEvent.KEYCODE_A,false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER,ArcadeInput.map(1,KeyEvent.KEYCODE_BUTTON_A,true));
        assertEquals(KeyEvent.KEYCODE_BACK,ArcadeInput.map(8,KeyEvent.KEYCODE_ESCAPE,false));
        assertEquals(KeyEvent.KEYCODE_BUTTON_B,ArcadeInput.map(8,KeyEvent.KEYCODE_B,false));
        assertEquals(ArcadeInput.NONE,ArcadeInput.map(2,KeyEvent.KEYCODE_BUTTON_L1,true));
        assertFalse(ArcadeInput.repeats(12,KeyEvent.KEYCODE_DPAD_CENTER));
        assertFalse(ArcadeInput.repeats(11,KeyEvent.KEYCODE_DPAD_UP));
        assertTrue(ArcadeInput.repeats(6,KeyEvent.KEYCODE_DPAD_RIGHT));
    }
    @Test public void aliasKeysAndMultipleDevicesReleaseIndependently(){
        ArcadeInput input=new ArcadeInput();
        input.press(1,KeyEvent.KEYCODE_W,KeyEvent.KEYCODE_DPAD_UP);
        input.press(2,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_UP);
        input.release(1,KeyEvent.KEYCODE_W);assertEquals(-1f,input.y(),0f);
        input.press(1,KeyEvent.KEYCODE_S,KeyEvent.KEYCODE_DPAD_DOWN);assertEquals(0f,input.y(),0f);
        input.release(2,KeyEvent.KEYCODE_DPAD_UP);assertEquals(1f,input.y(),0f);
        input.clear();assertEquals(0f,input.y(),0f);assertFalse(input.isHeld(KeyEvent.KEYCODE_DPAD_DOWN));
    }
    @Test public void letterboxedPointerHitsEveryCardAndRejectsGaps(){
        GameViewport v=new GameViewport();
        for(int[] size:new int[][]{{1920,1080},{1600,1200},{1280,720}}){
            v.resize(size[0],size[1]);
            for(int slot=0;slot<GameCatalog.slots();slot++){
                float rawX=v.left+(GameCatalog.cardX(slot)+180)*v.scale;
                float rawY=v.top+(GameCatalog.cardY(slot)+55)*v.scale;
                assertEquals(slot,GameCatalog.cardAt(v.x(rawX),v.y(rawY),0f));
            }
            assertEquals(-1,GameCatalog.cardAt(v.x(0),v.y(0),0f));
        }
        /* v0.2.6.4: the v4 four-column grid leaves a CARD_GAP_X gutter between cards and a
           CARD_GAP_Y gap between rows; both dead zones must reject the hit. */
        assertEquals(-1,GameCatalog.cardAt(
                GameCatalog.CARD_LEFT+GameCatalog.CARD_W+GameCatalog.CARD_GAP_X/2f,
                GameCatalog.cardY(0)+GameCatalog.CARD_H/2f,0f));
        assertEquals(-1,GameCatalog.cardAt(GameCatalog.CARD_LEFT+GameCatalog.CARD_W/2f,
                GameCatalog.cardY(0)+GameCatalog.CARD_H+GameCatalog.CARD_GAP_Y/2f,0f));
        assertFalse(GameCatalog.mouse(13));assertFalse(GameCatalog.immersive(13));assertFalse(GameCatalog.mouse(12));assertTrue(GameCatalog.mouse(8));assertTrue(GameCatalog.mouse(9));
        assertEquals(0,GameCatalog.devices(2)&GameCatalog.REMOTE);
    }
    @Test public void gomokuMouseSelectsDifficultyAndNearestEmptyIntersection()throws Exception{
        RemoteMiniGames g=new RemoteMiniGames();g.start(6,0);
        g.onPointerClick(6,760,360,1);assertEquals(2,read(g,"gomokuDifficulty"));
        g.onPointerClick(6,640,420,2);
        g.onPointerClick(6,360+7*36+5,138+7*36-4,3);
        int[][] stones=(int[][])read(g,"stones");assertEquals(1,stones[7][7]);
        g.onPointerClick(6,360+8*36,138+7*36,4);assertEquals(0,stones[7][8]);
        set(g,"aiDue",0L);g.onPointerClick(6,360+7*36,138+7*36,5);assertEquals(1,stones[7][7]);
        assertFalse(g.onPointerClick(6,100,500,6));
    }
    @Test public void breakoutMouseClampsPaddleAndCannotMoveDuringPause()throws Exception{
        RemoteMiniGames g=new RemoteMiniGames();g.start(5,0);
        assertTrue(g.onPointerMove(5,41,400));assertEquals(140f,(Float)read(g,"paddleX"),0f);
        assertEquals(140f,(Float)read(g,"ballX"),0f);
        assertTrue(g.onPointerClick(5,1200,400,1));assertEquals(1140f,(Float)read(g,"paddleX"),0f);
        assertEquals(true,read(g,"ballLaunched"));
        g.pause(2);assertFalse(g.onPointerMove(5,300,400));
        g.draw(new Canvas(),5,5000);assertEquals(1140f,(Float)read(g,"paddleX"),0f);
        assertFalse(g.onPointerMove(5,300,700));
    }
    @Test public void tetrisHardDropLocksExactlyOnePiece()throws Exception{
        RemoteMiniGames g=new RemoteMiniGames();g.start(3,0);
        g.onKeyDown(3,KeyEvent.KEYCODE_SPACE,1);
        int[][] well=(int[][])read(g,"well");int count=0;
        for(int[] row:well)for(int value:row)if(value!=0)count++;
        assertEquals(4,count);assertEquals(0,read(g,"pieceY"));
    }
    @Test public void pausedArcadeDoesNotAdvancePlaneRunnerCarsOrAi()throws Exception{
        Canvas canvas=new Canvas();
        for(int game:new int[]{5,8,9,11,12}){
            RemoteMiniGames g=new RemoteMiniGames();g.start(game,100);
            if(game==8)g.onKeyDown(8,KeyEvent.KEYCODE_DPAD_CENTER,110);
            g.draw(canvas,game,150);g.pause(160);
            long frozen=(Long)call(g,"gameTime",new Class<?>[]{long.class},5000L);
            assertEquals(160L,frozen);
            g.draw(canvas,game,5000);g.draw(canvas,game,9000);
            assertTrue(g.isPaused());
            g.onKeyDown(game,KeyEvent.KEYCODE_DPAD_CENTER,10000);
            assertFalse(g.isPaused());
            assertEquals(160L,call(g,"gameTime",new Class<?>[]{long.class},10000L));
        }
        RemoteMiniGames g=new RemoteMiniGames();g.start(12,0);
        PlaneWarsGame plane=(PlaneWarsGame)read(g,"planeWars");
        g.setMovement(1,0);g.draw(canvas,12,32);
        float before=(Float)read(plane,"x");g.pause(40);g.draw(canvas,12,10000);
        assertEquals(before,(Float)read(plane,"x"),0f);assertEquals(3,read(plane,"bombs"));
        g.onKeyDown(12,KeyEvent.KEYCODE_DPAD_CENTER,10010);assertEquals(3,read(plane,"bombs"));
        g.draw(canvas,12,10040);assertEquals(before,(Float)read(plane,"x"),0f);
    }
    @Test public void dinosaurIsTheWebGameInsteadOfANativeOne(){
        /* v0.2.5.1: 原生恐龙删除，改成内嵌网页 https://dinosaur.game/zh/dinosaur-game */
        assertTrue(WebGameModule.isWeb(9));
        assertEquals("https://dinosaur.game/zh/dinosaur-game", WebGameModule.url(9));
        assertFalse(WebGameModule.isWeb(8));
        RemoteMiniGames g=new RemoteMiniGames();
        assertFalse("网页游戏不归遥控小游戏管", g.onKeyDown(9,KeyEvent.KEYCODE_DPAD_CENTER,100));
    }


    @Test public void landlordMouseUsesRaisedCardBoundsAndPlayButton()throws Exception{
        LandlordGame g=new LandlordGame();g.start(new Random(42));
        g.onPointerClick(450,345,0);g.onPointerClick(600,410,1);
        assertEquals(20,((List<?>)read(g,"hand")).size());
        g.onPointerClick(130,450,2);assertTrue(((boolean[])read(g,"selected"))[0]);
        g.onPointerClick(130,420,3);assertFalse(((boolean[])read(g,"selected"))[0]);
        g.onPointerClick(130,450,4);g.onPointerClick(850,580,5);
        assertEquals(19,((List<?>)read(g,"hand")).size());assertEquals(1,read(g,"turn"));
        g.onPointerClick(20,20,6);assertEquals(19,((List<?>)read(g,"hand")).size());
    }
    @Test public void landlordBottomCardsAndTwoPassesReturnToLeader()throws Exception{
        LandlordGame g=new LandlordGame();g.start(new Random(10));g.onKey(KeyEvent.KEYCODE_DPAD_CENTER,0);
        @SuppressWarnings("unchecked") List<List<?>> other=(List<List<?>>)read(g,"others");
        assertEquals(54,((List<?>)read(g,"hand")).size()+other.get(0).size()+other.get(1).size());
        g.onKey(KeyEvent.KEYCODE_DPAD_CENTER,1);g.onKey(KeyEvent.KEYCODE_DPAD_UP,2);
        call(g,"pass",new Class<?>[]{int.class,long.class},1,3L);
        call(g,"pass",new Class<?>[]{int.class,long.class},2,4L);
        assertEquals(0,read(g,"turn"));assertTrue(((List<?>)read(g,"lastRanks")).isEmpty());
    }
    @Test public void mazeCountsOrdinaryAndPowerPelletsInAllLevels()throws Exception{
        MazeChaseGame game=new MazeChaseGame();game.start();
        for(int level=0;level<12;level++){
            int count=0;char[][] maze=(char[][])read(game,"maze");
            for(char[] row:maze)for(char cell:row)if(cell=='.'||cell=='o')count++;
            assertEquals(count,read(game,"pellets"));game.nextLevel();
        }
    }
    @Test public void allGameScreensCanRenderAndReceiveCanonicalInput(){
        RemoteMiniGames games=new RemoteMiniGames();Canvas canvas=new Canvas();
        for(int game=3;game<=13;game++){
            games.start(game,100);games.draw(canvas,game,132);
            games.onKeyDown(game,KeyEvent.KEYCODE_DPAD_CENTER,140);
            games.setMovement(.5f,0);games.draw(canvas,game,172);
            games.onKeyUp(game,KeyEvent.KEYCODE_DPAD_CENTER,180);
            games.pause(190);games.draw(canvas,game,5000);
            games.onKeyDown(game,KeyEvent.KEYCODE_DPAD_CENTER,5100);games.draw(canvas,game,5132);
        }
    }
    @Test public void landlordShowsEveryPlayersActionDuringCurrentTrick()throws Exception{
        LandlordGame game=new LandlordGame();game.start(new Random(42));
        game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,0);
        boolean[] selected=(boolean[])read(game,"selected");selected[0]=true;
        call(game,"playSelected",new Class<?>[]{long.class},10L);
        call(game,"update",new Class<?>[]{long.class},700L);
        call(game,"update",new Class<?>[]{long.class},1400L);
        List<?> plays=(List<?>)read(game,"trickPlays");
        assertEquals(3,plays.size());
        int[] seats=new int[3];for(int i=0;i<3;i++)seats[i]=(Integer)read(plays.get(i),"seat");
        Arrays.sort(seats);assertArrayEquals(new int[]{0,1,2},seats);
        game.draw(new android.graphics.Canvas(),new android.graphics.Paint(),1500,true);
    }
    private int[] pathToPellet(MazeChaseGame game)throws Exception{
        char[][] maze=(char[][])read(game,"maze");int x=(Integer)read(game,"px"),y=(Integer)read(game,"py");
        int start=y*17+x;int[] previous=new int[17*11],direction=new int[17*11];Arrays.fill(previous,-1);
        java.util.ArrayDeque<Integer> queue=new java.util.ArrayDeque<>();queue.add(start);previous[start]=start;
        int[] dx={0,1,0,-1},dy={-1,0,1,0};int target=-1;
        while(!queue.isEmpty()){
            int at=queue.remove(),cx=at%17,cy=at/17;
            if(at!=start&&(maze[cy][cx]=='.'||maze[cy][cx]=='o')){target=at;break;}
            for(int d=0;d<4;d++){int nx=cx+dx[d],ny=cy+dy[d],next=ny*17+nx;
                if(nx>=0&&nx<17&&ny>=0&&ny<11&&maze[ny][nx]!='#'&&previous[next]<0){previous[next]=at;direction[next]=d;queue.add(next);}}
        }
        if(target<0)return null;java.util.ArrayList<Integer> reverse=new java.util.ArrayList<>();
        while(target!=start){reverse.add(direction[target]);target=previous[target];}
        int[] result=new int[reverse.size()];for(int i=0;i<result.length;i++)result[i]=reverse.get(result.length-1-i);return result;
    }
    @Test public void everyMazeLevelIncludingLevelTwoCanClearEveryPellet()throws Exception{
        for(int level=1;level<=12;level++){
            MazeChaseGame game=new MazeChaseGame();set(game,"level",level);call(game,"newLevel",new Class<?>[0]);
            @SuppressWarnings("unchecked") List<Object> ghosts=(List<Object>)read(game,"ghosts");ghosts.clear();
            int moves=0;
            while((Integer)read(game,"pellets")>0&&moves<1000){
                int[] path=pathToPellet(game);assertNotNull("Level "+level+" has a reachable remaining pellet",path);
                int[] dx={0,1,0,-1},dy={-1,0,1,0};
                for(int d:path){int x=(Integer)read(game,"px"),y=(Integer)read(game,"py");
                    call(game,"stepPlayer",new Class<?>[]{int.class,int.class},x+dx[d],y+dy[d]);moves++;
                }
            }
            assertEquals("Level "+level+" clears without an unreachable pellet",0,read(game,"pellets"));
            assertEquals(true,read(game,"won"));
        }
    }
    @Test public void mazeLevelTwoUsesForgivingGhostTimingAndKeepsDotsAfterHit()throws Exception{
        MazeChaseGame game=new MazeChaseGame();set(game,"level",2);call(game,"newLevel",new Class<?>[0]);
        assertEquals(1,((List<?>)read(game,"ghosts")).size());assertEquals(3,read(game,"ghostMoveInterval"));
        int px=(Integer)read(game,"px"),py=(Integer)read(game,"py");int tx=-1,ty=-1;
        int[][] offsets={{0,-1},{1,0},{0,1},{-1,0}};
        for(int[] d:offsets)if((Boolean)call(game,"open",new Class<?>[]{int.class,int.class},px+d[0],py+d[1])){tx=px+d[0];ty=py+d[1];break;}
        assertTrue(tx>=0);int pellets=(Integer)read(game,"pellets");
        Object ghost=((List<?>)read(game,"ghosts")).get(0);set(ghost,"x",tx);set(ghost,"y",ty);
        call(game,"stepPlayer",new Class<?>[]{int.class,int.class},tx,ty);
        assertEquals(2,read(game,"lives"));assertEquals(pellets-1,read(game,"pellets"));
        assertEquals(1,read(game,"px"));assertEquals(1,read(game,"py"));
        assertEquals("After respawning, collected dots stay cleared",pellets-1,read(game,"pellets"));
        assertEquals(3,read(game,"ghostMoveInterval"));
    }
}
