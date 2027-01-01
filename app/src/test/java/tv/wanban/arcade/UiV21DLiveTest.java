package tv.wanban.arcade;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
public class UiV21DLiveTest {
    @Test public void remoteConfirmationBelongsToTheGuideRatherThanTheFocusedPlayer(){
        for(int key:new int[]{android.view.KeyEvent.KEYCODE_DPAD_CENTER,android.view.KeyEvent.KEYCODE_ENTER,android.view.KeyEvent.KEYCODE_BUTTON_A})
            assertTrue(LiveProbeActivity.isNavigationKey(key));
        assertFalse(LiveProbeActivity.isNavigationKey(android.view.KeyEvent.KEYCODE_VOLUME_UP));
        assertFalse(LiveProbeActivity.isNavigationKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        LiveListNav nav=new LiveListNav();nav.setGroups(Arrays.asList("一","二"),Arrays.asList(new int[]{0,1},new int[]{2,3}),0);
        nav.open(0);nav.down();nav.right();nav.down();assertEquals(3,nav.confirm());
    }
    @Test public void directHlsRemainsPlayableWithoutProgramGuide(){
        String source="https://example.invalid/fixture.m3u8";
        java.util.List<tv.wanban.service.live.LiveProbeConfig.Channel> channels=tv.wanban.service.live.LiveProbeConfig.channelsForSource(source,"#EXTM3U\n#EXT-X-TARGETDURATION:8\n#EXTINF:8,\nsegment.ts",new java.util.ArrayList<>());
        assertEquals(1,channels.size());assertEquals(source,channels.get(0).url);
        assertTrue(tv.wanban.service.live.LiveProbeConfig.channelsForSource(source,"#EXTM3U\n",new java.util.ArrayList<>()).isEmpty());
        assertEquals(1,tv.wanban.service.live.LiveProbeConfig.channelsForSource(source,"#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100\nstream/index.m3u8",new java.util.ArrayList<>()).size());
    }
    @Test public void touchingGroupDoesNotSwitchChannelUntilChannelIsChosen(){
        LiveListNav nav=new LiveListNav();nav.setGroups(Arrays.asList("一","二"),Arrays.asList(new int[]{0,1},new int[]{2,3,4}),1);nav.open(1);
        assertTrue(nav.pickGroup(1));assertEquals(1,nav.group());assertEquals(LiveListNav.PANE_LEFT,nav.pane());
        assertEquals(4,nav.pickChannel(2));assertEquals(LiveListNav.PANE_RIGHT,nav.pane());
        assertFalse(nav.pickGroup(99));assertEquals(-1,nav.pickChannel(99));assertEquals(4,nav.currentChannelIndex());
    }
}
