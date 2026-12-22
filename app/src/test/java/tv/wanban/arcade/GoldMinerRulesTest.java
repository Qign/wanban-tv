package tv.wanban.arcade;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallConsistencyCheck;
import tv.wanban.service.nes.NesRom;
import tv.wanban.apps.builtin.RemoteMiniGames;
import tv.wanban.apps.builtin.GoldMinerGame;

public class GoldMinerRulesTest {
    private Object read(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
    private void set(Object o,String name,Object v)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,v);}
    private Object call(Object o,String name,Class<?>[] types,Object...args)throws Exception{Method m=o.getClass().getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(o,args);}

    @Test public void fiveTargetsStartGentleAndRiseGradually()throws Exception{
        Field targetField=GoldMinerGame.class.getDeclaredField("TARGETS");targetField.setAccessible(true);
        int[] targets=(int[])targetField.get(null);
        assertArrayEquals(new int[]{250,450,750,1150,1600},targets);
        for(int i=1;i<targets.length;i++)assertTrue(targets[i]>targets[i-1]);
        assertEquals(90_000,GoldMinerGame.ROUND_MS);
    }
    @Test public void sweepCollisionFindsSmallItemsBetweenFrames(){
        float t=GoldMinerGame.segmentCircleHit(640,210,640,245,640,228,17);
        assertTrue("the hook segment crosses the item",t>=0&&t<=1);
        assertEquals(-1,GoldMinerGame.segmentCircleHit(640,210,640,245,700,228,17),0f);
        assertTrue(GoldMinerGame.segmentCircleHit(0,0,10,0,5,0,2)<=1);
    }
    @Test public void everyLevelSpawnsItsConfiguredObjectsWithoutOverlap()throws Exception{
        int[] expected={13,18,19,25,24};
        GoldMinerGame game=new GoldMinerGame();game.start(0);set(game,"unlocked",5);
        for(int level=0;level<5;level++){
            set(game,"selectedLevel",0);
            for(int i=0;i<level;i++)game.onKey(KeyEvent.KEYCODE_DPAD_RIGHT,10+i);
            game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,20+level);
            assertEquals(level,read(game,"currentLevel"));
            @SuppressWarnings("unchecked") ArrayList<GoldMinerGame.Item> items=(ArrayList<GoldMinerGame.Item>)read(game,"items");
            assertEquals(expected[level],items.size());
            for(int i=0;i<items.size();i++){
                GoldMinerGame.Item a=items.get(i);
                assertTrue(a.x-a.kind.radius>=86);assertTrue(a.x+a.kind.radius<=1194);
                assertTrue(a.y-a.kind.radius>=230);assertTrue(a.y+a.kind.radius<=625);
                for(int j=0;j<i;j++){
                    GoldMinerGame.Item b=items.get(j);float min=a.kind.radius+b.kind.radius+7;
                    assertTrue("objects don't overlap",(a.x-b.x)*(a.x-b.x)+(a.y-b.y)*(a.y-b.y)>=min*min);
                }
            }
            set(game,"state",GoldMinerGame.SELECT);set(game,"selectedLevel",level);
        }
    }
    @Test public void confirmLaunchesOneHookAndDirectionKeysDoNothing()throws Exception{
        GoldMinerGame game=new GoldMinerGame();game.start(0);game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,1);
        assertEquals(GoldMinerGame.RUNNING,read(game,"state"));
        assertEquals(GoldMinerGame.SWING,read(game,"hookMode"));
        game.onKey(KeyEvent.KEYCODE_DPAD_RIGHT,2);assertEquals(GoldMinerGame.SWING,read(game,"hookMode"));
        game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,3);assertEquals(GoldMinerGame.OUT,read(game,"hookMode"));
        float length=(Float)read(game,"hookLength");game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,4);
        assertEquals(GoldMinerGame.OUT,read(game,"hookMode"));assertEquals(length,(Float)read(game,"hookLength"),0f);
    }
    @Test public void tntClearsNearbyItemsAndReturnsEmpty()throws Exception{
        GoldMinerGame game=new GoldMinerGame();game.start(0);game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,1);
        @SuppressWarnings("unchecked") ArrayList<GoldMinerGame.Item> items=(ArrayList<GoldMinerGame.Item>)read(game,"items");items.clear();
        GoldMinerGame.Item tnt=new GoldMinerGame.Item(GoldMinerGame.ItemKind.TNT,640,228);
        items.add(tnt);items.add(new GoldMinerGame.Item(GoldMinerGame.ItemKind.SMALL_GOLD,700,228));
        items.add(new GoldMinerGame.Item(GoldMinerGame.ItemKind.DIAMOND,900,228));
        set(game,"hookMode",GoldMinerGame.OUT);set(game,"launchAngle",0f);set(game,"hookLength",54f);set(game,"lastFrame",100L);
        call(game,"update",new Class<?>[]{long.class},150L);
        assertEquals(GoldMinerGame.RETURN,read(game,"hookMode"));assertNull(read(game,"grabbed"));
        assertEquals(1,items.size());assertEquals(GoldMinerGame.ItemKind.DIAMOND,items.get(0).kind);
        assertTrue((Long)read(game,"explosionUntil")>150L);
    }
    @Test public void heavyItemsReturnMoreSlowlyAndPayAfterArrival()throws Exception{
        GoldMinerGame diamond=new GoldMinerGame();diamond.start(0);diamond.onKey(KeyEvent.KEYCODE_DPAD_CENTER,1);
        set(diamond,"hookMode",GoldMinerGame.RETURN);set(diamond,"hookLength",200f);
        set(diamond,"grabbed",new GoldMinerGame.Item(GoldMinerGame.ItemKind.DIAMOND,640,300));
        call(diamond,"retract",new Class<?>[]{float.class,long.class},.1f,1000L);
        float light=(Float)read(diamond,"hookLength");
        GoldMinerGame stone=new GoldMinerGame();stone.start(0);stone.onKey(KeyEvent.KEYCODE_DPAD_CENTER,1);
        set(stone,"hookMode",GoldMinerGame.RETURN);set(stone,"hookLength",200f);
        set(stone,"grabbed",new GoldMinerGame.Item(GoldMinerGame.ItemKind.LARGE_ROCK,640,300));
        call(stone,"retract",new Class<?>[]{float.class,long.class},.1f,1000L);
        assertTrue((Float)read(stone,"hookLength")>light);
        set(diamond,"hookLength",40f);set(diamond,"grabbed",new GoldMinerGame.Item(GoldMinerGame.ItemKind.DIAMOND,640,300));
        call(diamond,"retract",new Class<?>[]{float.class,long.class},.1f,1100L);
        assertEquals(300,read(diamond,"levelIncome"));assertNull(read(diamond,"grabbed"));
    }
    @Test public void successfulLevelsUnlockNextAndFailedLevelsRetry()throws Exception{
        GoldMinerGame game=new GoldMinerGame();game.start(0);game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,1);
        set(game,"levelIncome",250);call(game,"finish",new Class<?>[]{boolean.class},true);
        assertEquals(2,read(game,"unlocked"));assertEquals(250,read(game,"campaignTotal"));
        game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,10);assertEquals(1,read(game,"currentLevel"));assertEquals(GoldMinerGame.RUNNING,read(game,"state"));
        set(game,"levelStart",0L);call(game,"update",new Class<?>[]{long.class},GoldMinerGame.ROUND_MS+1L);
        assertEquals(GoldMinerGame.RESULT,read(game,"state"));assertEquals(false,read(game,"levelWon"));
        game.onKey(KeyEvent.KEYCODE_DPAD_CENTER,GoldMinerGame.ROUND_MS+10L);
        assertEquals(1,read(game,"currentLevel"));assertEquals(GoldMinerGame.RUNNING,read(game,"state"));
        assertEquals(250,read(game,"campaignTotal"));
    }
    @Test public void pauseFreezesSwingAndRoundTimer(){
        RemoteMiniGames games=new RemoteMiniGames();games.start(13,0);games.onKeyDown(13,KeyEvent.KEYCODE_DPAD_CENTER,10);
        GoldMinerGame game;
        try{game=(GoldMinerGame)read(games,"goldMiner");}catch(Exception e){throw new AssertionError(e);}
        int before=game.remaining(100);games.pause(100);games.draw(new Canvas(),13,50_000);
        try{assertEquals(before,game.remaining((Long)call(games,"gameTime",new Class<?>[]{long.class},50_000L)));}catch(Exception e){throw new AssertionError(e);}
        games.onKeyDown(13,KeyEvent.KEYCODE_DPAD_CENTER,50_100);
        assertFalse(games.isPaused());
        try{assertEquals(before,game.remaining((Long)call(games,"gameTime",new Class<?>[]{long.class},50_100L)));}catch(Exception e){throw new AssertionError(e);}
        games.draw(new Canvas(),13,50_200);
        assertTrue(game.remaining(50_200)<before);
    }
    @Test public void catalogShowsGoldMinerOnTheCardThatLaunchesIt(){
        /* one data path: the slot resolves to the game, the game supplies every field */
        int slot=GameCatalog.slotOfGame(13);
        /* v0.4.0.3: 内置 FC 两张卡（14 / 15）下线，黄金矿工随之前移两格，槽位 14 → 12。
           v0.4.0.5: 10 迷宫追逐移出宿主（改渠道 DEX 小应用），再前移一格，槽位 12 → 11。 */
        assertEquals(11,slot);
        /* 槽位总数跟着注册表走：v0.4.0.3 下线内置 FC 并新增 22 节奏接物，注册表 17 行；
           EXPECTED_ROWS 是下限基准（v0.4.0.5 起 16），所以按"不少于下限"断言。 */
        assertTrue(GameCatalog.slots() >= HallConsistencyCheck.EXPECTED_ROWS);
        assertEquals("黄金矿工",GameCatalog.titleOfSlot(slot));
        assertEquals("金",GameCatalog.iconOfSlot(slot));
        assertEquals(13,GameCatalog.gameOfSlot(slot));
        /* v0.2.6.4 switched to the v4 four-column grid, so derive the row from COLUMNS
           instead of hardcoding it. */
        int row=slot/GameCatalog.COLUMNS;
        int col=slot%GameCatalog.COLUMNS;
        float rowY=GameCatalog.CARD_TOP+row*(GameCatalog.CARD_H+GameCatalog.CARD_GAP_Y);
        assertEquals(rowY,GameCatalog.cardY(slot),0f);
        assertEquals(slot,GameCatalog.cardAt(
                GameCatalog.CARD_LEFT+col*(GameCatalog.CARD_W+GameCatalog.CARD_GAP_X)+40f,
                rowY+40f,0f));
        assertEquals(GameCatalog.meta(13).devices,GameCatalog.devicesOfSlot(slot));
        assertTrue((GameCatalog.devices(13)&GameCatalog.REMOTE)!=0);
        assertFalse(GameCatalog.immersive(13));assertFalse(GameCatalog.mouse(13));
    }
    @Test public void builtInEmulatorTableIsEmptyAfterRetirement(){
        /* v0.4.0.3: 内置两作（14 坦克大战·FC / 15 炸弹人·FC）下线，改到市场自行下载。
           清单、注册与 id 区间必须同时为空，避免大厅再留两张打不开的 FC 卡片。 */
        assertEquals(0,NesRom.ALL.length);
        assertEquals(13,NesRom.LAST_ID);
        assertEquals(NesRom.LAST_ID-NesRom.FIRST_ID+1,NesRom.ALL.length);
        assertNull(NesRom.byId(14));
        assertNull(NesRom.byId(15));
        assertFalse(NesRom.isNesId(14));
        assertFalse(NesRom.isNesId(15));
        assertEquals("RIGHTS UNVERIFIED",NesRom.RIGHTS_NOTICE);
        assertEquals(GameRegistry.get().all().get(0).id,GameCatalog.gameOfSlot(0));
        assertEquals(GameCatalog.meta(GameCatalog.gameOfSlot(0)).name,GameCatalog.titleOfSlot(0));
    }
}
