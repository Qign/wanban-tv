package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import tv.wanban.core.hall.WeakToast;
import tv.wanban.core.input.PadLayout;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.service.plugin.PadLayoutParser;

/** 0.5.2.7（0.5.2.6 反馈收口）纯逻辑用例：弱提示栈、icon/cover 解析、手柄颜色配置。 */
public class V0527ChangesTest {

    @Test public void weakToastStacksThreeFadesAndExpiresAfterFiveSeconds() {
        WeakToast toast = new WeakToast();
        toast.post("第一条", 0L);
        toast.post("第二条", 100L);
        toast.post("第三条", 200L);
        toast.post("第四条", 300L);
        List<WeakToast.Item> list = toast.visible(400L);
        assertEquals(3, list.size());
        assertEquals("第四条", list.get(0).text);
        assertEquals("第三条", list.get(1).text);
        assertEquals("第二条", list.get(2).text);
        assertEquals(1f, WeakToast.ALPHA_FACTORS[0], 0.001f);
        assertEquals(0.65f, WeakToast.ALPHA_FACTORS[1], 0.001f);
        assertEquals(0.35f, WeakToast.ALPHA_FACTORS[2], 0.001f);

        /* 相同最新文案只续期不叠罗汉：第四条续期到 1000 后，在 t=6000 才过期 */
        toast.post("第四条", 1000L);
        assertEquals(3, toast.visible(1001L).size());
        assertEquals(1, toast.visible(5999L).size());
        assertTrue(toast.hasVisible(5999L));
        assertFalse(toast.hasVisible(6000L));
    }

    @Test public void weakToastIgnoresBlank() {
        WeakToast toast = new WeakToast();
        toast.post("  ", 0L);
        toast.post(null, 0L);
        assertFalse(toast.hasVisible(1L));
    }

    @Test public void sourceIndexResolvesOptionalIconAndCoverUrls() throws Exception {
        String json = "{\"version\":2,\"repo\":\"https://example.com/repo/\",\"base\":\"apps/\","
                + "\"proxy\":\"https://gh-proxy.org/\",\"items\":[{"
                + "\"id\":\"tv.wanban.demo\",\"name\":\"演示\",\"type\":\"app\",\"kind\":\"DEX\","
                + "\"version\":\"0.1.0\",\"apiVersion\":1,\"entry\":\"tv.wanban.demo.App\","
                + "\"file\":\"tv.wanban.demo/0.1.0.wba\",\"size\":100,\"sha256\":\""
                + repeat('a', 64) + "\",\"icon\":\"icons/demo.png\",\"cover\":\"covers/demo.png\"}]}";
        SourceIndex.Item item = SourceIndex.parseSource(json, "src").items.get(0);
        assertEquals("icons/demo.png", item.icon);
        assertEquals("covers/demo.png", item.cover);
        assertEquals("https://gh-proxy.org/https://example.com/repo/icons/demo.png", item.iconUrl);
        assertEquals("https://example.com/repo/icons/demo.png", item.iconUrlFallback);
        assertEquals("https://gh-proxy.org/https://example.com/repo/covers/demo.png", item.coverUrl);
        assertEquals("https://example.com/repo/covers/demo.png", item.coverUrlFallback);
    }

    @Test public void sourceIndexInvalidOrMissingArtworkFallsBackToEmptyUrls() throws Exception {
        String base = "{\"version\":2,\"repo\":\"https://example.com/repo/\",\"base\":\"apps/\","
                + "\"items\":[%s]}";
        String itemTpl = "{\"id\":\"tv.wanban.demo\",\"name\":\"演示\",\"type\":\"app\",\"kind\":\"DEX\","
                + "\"version\":\"0.1.0\",\"apiVersion\":1,\"entry\":\"tv.wanban.demo.App\","
                + "\"file\":\"tv.wanban.demo/0.1.0.wba\",\"size\":100,\"sha256\":\"" + repeat('b', 64) + "\"%s}";
        String none = SourceIndex.parseSource(String.format(base, String.format(itemTpl, "")), "src").items.get(0).coverUrl;
        assertEquals("", none);
        String traversal = SourceIndex.parseSource(
                String.format(base, String.format(itemTpl, ",\"icon\":\"../secret.png\",\"cover\":\"/abs.png\"")), "src")
                .items.get(0).iconUrl;
        assertEquals("", traversal);
    }

    @Test public void padLayoutColorsPerKeyAndGlobalFallback() {
        String json = "{\"version\":2,\"name\":\"配色\",\"color\":\"#2B3548\",\"textColor\":\"#E6ECF2\","
                + "\"styles\":[{\"id\":\"stick\",\"name\":\"左摇杆\",\"mode\":\"stick\",\"elements\":{"
                + "\"a\":{\"anchor\":\"right-bottom\",\"x\":100,\"y\":120,\"size\":80,\"color\":\"#C83E3E\",\"textColor\":\"#fff\"},"
                + "\"b\":{\"anchor\":\"right-bottom\",\"x\":220,\"y\":120,\"size\":80,\"color\":\"not-a-color\"}"
                + "}}],\"switch\":{\"anchor\":\"center-top\",\"x\":0,\"y\":36,\"size\":24,\"color\":\"#112233\"}}";
        List<String> warnings = new java.util.ArrayList<String>();
        PadLayout layout = PadLayoutParser.parse(json, warnings);
        assertNotNull(layout);
        assertEquals(Integer.valueOf(0xFF2B3548), layout.color);
        assertEquals(Integer.valueOf(0xFFE6ECF2), layout.textColor);
        PadLayout.Element a = layout.style(0).element("a");
        assertEquals(Integer.valueOf(0xFFC83E3E), layout.fillColorOf(a));
        assertEquals(Integer.valueOf(0xFFFFFFFF), layout.textColorOf(a));
        PadLayout.Element b = layout.style(0).element("b");
        assertEquals("非法颜色只回退默认色，不影响元素尺寸位置", Float.valueOf(220f), Float.valueOf(b.x));
        assertEquals(Integer.valueOf(0xFF2B3548), layout.fillColorOf(b));
        assertEquals(Integer.valueOf(0xFF112233), layout.fillColorOf(layout.switchElement));
        assertEquals(Integer.valueOf(0xFFE6ECF2), layout.textColorOf(layout.switchElement));
        assertFalse("bad color 有 warning 记录", warnings.isEmpty());
        assertNull(new PadLayout("空", java.util.Collections.<String, PadLayout.Element>emptyMap()).color);
    }

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }
}
