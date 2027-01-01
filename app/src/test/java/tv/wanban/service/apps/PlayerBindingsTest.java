package tv.wanban.service.apps;
import org.junit.Test;
import tv.wanban.sdk.*;
import static org.junit.Assert.*;

public class PlayerBindingsTest {
    private AppController[] live={device(11),device(22),device(33),device(44),device(55)};
    private boolean enabled=true;
    private int resets;
    private final PlayerBindings players=new PlayerBindings(()->live,()->enabled,()->resets++);
    private static AppController device(int id){return new AppController(id,"Device "+id,"gamepad",0);}
    @Test public void fourIndependentSlotsRejectStealingAndUnknownDevices() {
        for(int i=1;i<=4;i++)assertTrue(players.bind(i,i*11));
        assertFalse(players.bind(0,11));assertFalse(players.bind(5,55));
        assertFalse(players.bind(1,55));assertFalse(players.bind(2,999));
        for(int i=1;i<=4;i++)assertEquals(i,players.playerFor(i*11));
        assertEquals(0,players.playerFor(55));
        assertEquals(4,resets);
    }
    @Test public void movingDeviceFreesOldSlotAndUnbindIsIdempotent() {
        assertTrue(players.bind(1,11));assertTrue(players.bind(2,11));
        assertEquals(2,players.playerFor(11));assertTrue(players.bind(1,22));
        players.unbind(2);int before=resets;players.unbind(2);
        assertEquals(before,resets);assertEquals(0,players.playerFor(11));
        assertTrue(players.bind(2,33));
    }
    @Test public void disconnectReleasesSlotAndReconnectDoesNotJoinAutomatically() {
        players.bind(1,11);players.bind(2,22);
        live=new AppController[]{device(22)};
        assertEquals(1,players.controllers().length);assertEquals(0,players.playerFor(11));
        assertEquals(2,players.playerFor(22));
        live=new AppController[]{device(11),device(22)};
        assertEquals(0,players.playerFor(11));assertTrue(players.bind(1,11));
    }
    @Test public void retainedHandleCannotBindAfterSessionCloses() {
        players.bind(1,11);enabled=false;
        assertFalse(players.bind(2,22));assertEquals(0,players.controllers().length);
        assertEquals(0,players.playerFor(11));
    }
    @Test public void returnedArraysCannotMutateBindingsOrDeviceSnapshots() {
        players.bind(1,11);AppController[] copy=players.controllers();copy[0]=null;
        assertEquals(1,players.controllers()[0].player);
        AppController[] input={device(11)};
        DeviceInfo info=new DeviceInfo(1920,1080,1.5f,60,4,192,100,40,false,input);
        input[0]=null;AppController[] output=info.controllers();output[0]=null;
        assertEquals(11,info.controllers()[0].deviceId);
    }
    @Test public void inputPhaseCopyPreservesOriginAndPlayer() {
        InputEvent down=new InputEvent("confirm",InputEvent.DOWN,"gamepad",0,0,0,123,22,2);
        InputEvent up=down.withPhase(InputEvent.UP);
        assertEquals(22,up.deviceId);assertEquals(2,up.player);assertEquals(123,up.timeMs);
        assertEquals(InputEvent.UP,up.phase);
        assertEquals(0,InputEvent.key("confirm",InputEvent.DOWN,"remote",0).player);
    }
    @Test public void defaultInputAdapterStillCallsLegacyGameMethods() {
        int[] received={0};
        GameApp old=new GameApp(){
            public void start(long now){} public void draw(android.graphics.Canvas c,long now){}
            public boolean onKeyDown(String action,long now){received[0]++;return true;}
            public boolean onKeyUp(String action,long now){received[0]--;return true;}
            public void pause(long now){} public void resume(long now){} public void stop(){}
        };
        assertTrue(old.onInput(InputEvent.key("confirm",InputEvent.DOWN,"gamepad",0)));
        assertEquals(1,received[0]);
        assertTrue(old.onInput(InputEvent.key("confirm",InputEvent.UP,"gamepad",0)));
        assertEquals(0,received[0]);old.releaseInputs();
    }
}
