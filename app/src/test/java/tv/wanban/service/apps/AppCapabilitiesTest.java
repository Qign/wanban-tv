package tv.wanban.service.apps;

import org.junit.Test;
import tv.wanban.sdk.Capabilities;
import tv.wanban.service.market.SourceIndex;
import static org.junit.Assert.*;

public class AppCapabilitiesTest {
    @Test public void declarationAndImplementationAreDifferent() throws Exception {
        SourceIndex.Item item = SourceIndex.parsePackageItem(
                "{\"version\":2,\"items\":[{\"id\":\"tv.wanban.pilot\",\"name\":\"Pilot\",\"type\":\"game\","
                + "\"kind\":\"DEX\",\"version\":\"1.0.0\",\"entry\":\"tv.wanban.Pilot\","
                + "\"capabilities\":[\"audio\",\"toast\",\"future.feature\"]}]}");
        assertTrue(AppCapabilities.supports(Capabilities.SAVE, true));
        assertFalse(AppCapabilities.canUse(item, Capabilities.SAVE, true));
        assertTrue(AppCapabilities.canUse(item, Capabilities.AUDIO, true));
        assertTrue(AppCapabilities.canUse(item, Capabilities.TOAST, true));
        assertFalse(AppCapabilities.canUse(item, Capabilities.TOAST, false));
        assertFalse(AppCapabilities.canUse(item, "future.feature", true));
        assertFalse(AppCapabilities.supports(null, true));
        assertFalse(AppCapabilities.canUse(null, Capabilities.AUDIO, true));
    }
}
