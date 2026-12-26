package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import tv.wanban.core.hall.DetailTypeLabel;
import tv.wanban.core.hall.WeakToast;
import tv.wanban.sdk.Capabilities;
import tv.wanban.service.apps.DexRuntime;
import tv.wanban.service.market.SourceIndex;

/** 0.5.2.8「后续沟通」2/3：详情卡载体类型标签、SDK v1 toast 能力、手机虚拟按键避让。 */
public class V0528FollowUpTest {

    @Test public void detailTypeLabelFollowsCarrierTaxonomy() {
        assertEquals("FC 经典", DetailTypeLabel.of("fc", "", "", false));
        assertEquals("FC 经典", DetailTypeLabel.of("nes", "", "", false));
        assertEquals("FC 经典", DetailTypeLabel.of("game", "EMU", "", false));
        assertEquals("H5", DetailTypeLabel.of("web", "", "", true));
        assertEquals("Web", DetailTypeLabel.of("web", "", "", false));
        assertEquals("Web", DetailTypeLabel.of("game", "WEB", "game", false));
        assertEquals("小游戏", DetailTypeLabel.of("app", "DEX", "game", false));
        assertEquals("小应用", DetailTypeLabel.of("app", "DEX", "app", false));
        assertEquals("", DetailTypeLabel.of("", "", "", false));
    }

    @Test public void sdkToastCapabilityIsKnownAndDeclaredOnly() throws Exception {
        assertTrue(Capabilities.isKnown(Capabilities.TOAST));
        assertTrue(DexRuntime.acceptsToast(item("[\"toast\"]")));
        assertFalse(DexRuntime.acceptsToast(item("[\"save\"]")));
        assertFalse(DexRuntime.acceptsToast(null));
    }

    @Test public void weakToastNarrowsWhenPhonePadVisible() {
        assertEquals(0.27f, WeakToast.textWidthRatio(true), 0.001f);
        assertEquals(0.62f, WeakToast.textWidthRatio(false), 0.001f);
        assertTrue(WeakToast.textWidthRatio(true) < WeakToast.textWidthRatio(false));
    }

    private static SourceIndex.Item item(String capabilities) throws Exception {
        String json = "{\"version\":2,\"repo\":\"https://example.com/repo/\",\"base\":\"apps/\","
                + "\"items\":[{\"id\":\"tv.wanban.demo\",\"name\":\"演示\",\"type\":\"game\",\"kind\":\"DEX\","
                + "\"version\":\"0.1.0\",\"apiVersion\":1,\"entry\":\"tv.wanban.demo.App\","
                + "\"capabilities\":" + capabilities + ","
                + "\"file\":\"tv.wanban.demo/0.1.0.wba\",\"size\":100,\"sha256\":\""
                + repeat('a', 64) + "\"}]}";
        return SourceIndex.parseSource(json, "src").items.get(0);
    }

    private static String repeat(char c, int n) {
        StringBuilder out = new StringBuilder(n);
        for (int i = 0; i < n; i++) out.append(c);
        return out.toString();
    }
}
