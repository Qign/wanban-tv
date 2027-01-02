package tv.wanban.service.nes;
import org.junit.Test;
import static org.junit.Assert.*;
public class NesInputStateTest {
    @Test public void bothPortsCanMoveAndFireSimultaneously(){
        NesInputState s=new NesInputState();s.down(1,11,256,0);s.axes(1,11,128);s.down(2,22,1,0);s.axes(2,22,64);
        assertEquals(384,s.mask(1));assertEquals(65,s.mask(2));s.up(1,11,256,40);s.axes(1,11,0);assertEquals(0,s.mask(1));assertEquals(65,s.mask(2));
    }
    @Test public void startAndSelectLatchesAreIndependent(){
        NesInputState s=new NesInputState();s.down(1,11,8,100);s.up(1,11,8,101);s.down(2,22,4,150);s.up(2,22,4,151);
        s.tick(219);assertEquals(8,s.mask(1));assertEquals(4,s.mask(2));s.tick(220);assertEquals(0,s.mask(1));assertEquals(4,s.mask(2));s.tick(270);assertEquals(0,s.mask(2));
    }
    @Test public void aSecondQuickTapCannotCancelTheMinimumHold(){
        NesInputState s=new NesInputState();s.down(1,11,8,100);s.up(1,11,8,101);
        s.down(1,11,8,130);s.up(1,11,8,131);s.tick(249);assertEquals(8,s.mask(1));
        s.tick(250);assertEquals(0,s.mask(1));
    }
    @Test public void unplugClearsOnlyItsDeviceAndPendingReleases(){
        NesInputState s=new NesInputState();s.down(1,11,8,100);s.up(1,11,8,101);s.axes(1,11,128);s.down(2,22,256,101);
        s.releaseDevice(11);s.tick(500);assertEquals(0,s.mask(1));assertEquals(256,s.mask(2));s.down(1,33,1,600);assertEquals(1,s.mask(1));
    }
    @Test public void pauseClearDropsBothPortsAndOldReleasesCannotTouchReconnect(){
        NesInputState s=new NesInputState();s.down(1,11,8,100);s.down(2,22,8,100);s.clear();assertEquals(0,s.mask(1));assertEquals(0,s.mask(2));
        s.down(2,33,8,150);s.up(2,22,8,160);assertEquals(8,s.mask(2));
    }
    @Test public void reservedPlayersAndHostActionsCannotEnterNes(){
        NesInputState s=new NesInputState();assertFalse(s.down(3,1,1,0));assertFalse(s.down(0,1,1,0));assertFalse(s.down(1,1,1<<20,0));s.axes(4,2,128);assertEquals(0,s.mask(1));assertEquals(0,s.mask(2));
    }
    @Test public void sourceReleasesAndAxisCenterDoNotClearAnotherHeldKey(){
        NesInputState s=new NesInputState();s.down(1,11,128,0);s.axes(1,11,128);s.down(1,22,128,0);s.up(1,11,128,10);s.axes(1,11,0);
        assertEquals(128,s.mask(1));s.up(1,22,128,10);assertEquals(0,s.mask(1));
    }
}
