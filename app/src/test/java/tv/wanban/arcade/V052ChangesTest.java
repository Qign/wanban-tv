package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.view.KeyEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.junit.Test;

import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.plugin.PluginIndex;

/**
 * v0.5.2（Beta 0.5.2.1）：虚拟按键指针锁定 + 激进档 A/B + 插件清单解析/设置文案。
 */
public class V052ChangesTest {
    private static final String SHA =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    private static final String INDEX = "{"
            + "\"version\":1,"
            + "\"repo\":\"https://raw.githubusercontent.com/Qign/wanban-apps/main/\","
            + "\"base\":\"plugins/\","
            + "\"proxy\":\"https://gh-proxy.org/\","
            + "\"items\":[{"
            + "\"id\":\"tv.wanban.pad.h5\",\"name\":\"手机手柄 H5\",\"kind\":\"pad-h5\","
            + "\"version\":\"1.0.1\",\"api\":1,\"desc\":\"扫码手机手柄页面\","
            + "\"file\":\"pad-h5/1.0.1/handheld.html\",\"size\":70000,"
            + "\"sha256\":\"" + SHA + "\""
            + "}]}";

    /* ---------------- 插件清单 plugins.json ---------------- */

    @Test public void pluginIndexParsesPadEntryAndBuildsUrls() throws Exception {
        PluginIndex index = PluginIndex.parse(INDEX);
        assertEquals(1, index.version);
        assertEquals(1, index.items.size());
        assertEquals(0, index.warnings.size());
        PluginIndex.Item item = index.items.get(0);
        assertEquals("tv.wanban.pad.h5", item.id);
        assertEquals("pad-h5", item.kind);
        assertEquals("1.0.1", item.version);
        assertEquals(1, item.api);
        assertEquals(70000, item.size);
        assertEquals("https://gh-proxy.org/https://raw.githubusercontent.com/Qign/wanban-apps/main/"
                + "plugins/pad-h5/1.0.1/handheld.html", item.url);
        assertEquals("https://raw.githubusercontent.com/Qign/wanban-apps/main/"
                + "plugins/pad-h5/1.0.1/handheld.html", item.urlFallback);
        PluginIndex.Item latest = PluginIndex.latest(PluginIndex.KIND_PAD_H5, index.items,
                PluginIndex.HOST_API);
        assertNotNull(latest);
        assertEquals("1.0.1", latest.version);
    }

    @Test public void pluginIndexSkipsBadItemAndRejectsWrongVersion() throws Exception {
        String badItem = INDEX.replace("\"kind\":\"pad-h5\"", "\"kind\":\"Bad_Kind\"");
        PluginIndex index = PluginIndex.parse(badItem);
        assertEquals(0, index.items.size());
        assertEquals(1, index.warnings.size());
        assertTrue(index.warnings.get(0).contains("bad kind"));

        String badSha = INDEX.replace(SHA, "not-a-sha");
        assertEquals(0, PluginIndex.parse(badSha).items.size());

        try {
            PluginIndex.parse(INDEX.replace("\"version\":1,", "\"version\":2,"));
            fail("插件清单版本不是 1 必须拒绝");
        } catch (MiniJson.ParseException expected) {
            assertTrue(expected.getMessage().contains("version"));
        }
        try {
            PluginIndex.parse(INDEX.replace("https://raw.githubusercontent.com/", "http://raw."));
            fail("非 https 源必须拒绝");
        } catch (MiniJson.ParseException expected) {
            assertTrue(expected.getMessage().contains("https"));
        }
    }

    @Test public void latestIgnoresUnknownKindAndFutureApi() throws Exception {
        String json = "{\"version\":1,\"repo\":\"https://example.com/r/\",\"items\":["
                + "{\"id\":\"tv.wanban.pad.future\",\"name\":\"未来版\",\"kind\":\"pad-h5\","
                + "\"version\":\"9.9.9\",\"api\":2,\"file\":\"a.html\",\"size\":1,"
                + "\"sha256\":\"" + SHA + "\"},"
                + "{\"id\":\"tv.wanban.pad.old\",\"name\":\"旧版\",\"kind\":\"pad-h5\","
                + "\"version\":\"1.0.1\",\"api\":1,\"file\":\"b.html\",\"size\":1,"
                + "\"sha256\":\"" + SHA + "\"},"
                + "{\"id\":\"tv.wanban.pad.h5\",\"name\":\"新版\",\"kind\":\"pad-h5\","
                + "\"version\":\"1.0.10\",\"api\":1,\"file\":\"c.html\",\"size\":1,"
                + "\"sha256\":\"" + SHA + "\"},"
                + "{\"id\":\"tv.wanban.layout.one\",\"name\":\"布局\",\"kind\":\"pad-layout\","
                + "\"version\":\"1.0.0\",\"api\":1,\"file\":\"d.json\",\"size\":1,"
                + "\"sha256\":\"" + SHA + "\"}"
                + "]}";
        PluginIndex index = PluginIndex.parse(json);
        PluginIndex.Item pad = PluginIndex.latest(PluginIndex.KIND_PAD_H5, index.items,
                PluginIndex.HOST_API);
        assertNotNull(pad);
        assertEquals("1.0.10", pad.version);
        assertEquals("版本号按数字段比较，1.0.10 > 1.0.1", "tv.wanban.pad.h5", pad.id);
        PluginIndex.Item layout = PluginIndex.latest("pad-layout", index.items, PluginIndex.HOST_API);
        assertNotNull(layout);
        assertEquals("pad-layout", layout.kind);
        assertNull(PluginIndex.latest("core", index.items, PluginIndex.HOST_API));
    }

    @Test public void pluginVersionsOnlyGoUp() {
        assertTrue(PluginIndex.newer("1.0.1", "1.0.0"));
        assertTrue(PluginIndex.newer("1.0.1", ""));
        assertFalse(PluginIndex.newer("1.0.0", "1.0.0"));
        assertFalse(PluginIndex.newer("0.9.0", "1.0.0"));
        assertFalse(PluginIndex.newer("", "1.0.0"));
    }

    /* ---------------- 设置：扩展与插件分类 ---------------- */

    @Test public void settingsPluginsCategoryRowsAndValues() {
        assertEquals("扩展与插件", SettingsPage.categoryTitle(SettingsPage.CATEGORY_PLUGINS));
        assertEquals("扩展与插件", SettingsPage.CATEGORY_PLUGINS_TITLE);
        assertEquals(5, SettingsPage.PLUGIN_ROW_COUNT);
        assertEquals(5, SettingsPage.homeRowCount(SettingsPage.CATEGORY_PLUGINS));
        assertEquals("手机手柄 H5", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_PAD));
        assertEquals("恢复内置手柄页", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_RESET));
        assertEquals("虚拟手柄布局", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_LAYOUT));
        assertEquals("恢复内置布局", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_LAYOUT_RESET));
        assertEquals("模拟器核心", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_CORE));
        assertTrue(SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_PAD));
        assertTrue(SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_RESET));
        assertTrue("v0.5.2.2 布局行已启用", SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_LAYOUT));
        assertTrue(SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_LAYOUT_RESET));
        assertFalse("核心行仍为占位", SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_CORE));

        assertEquals("内置版", SettingsPage.pluginPadValue(false, false, 0, "", "1.0.0", ""));
        assertEquals("已装插件显示版本",
                "插件 v1.0.0", SettingsPage.pluginPadValue(false, false, 0, "1.0.0", "1.0.0", ""));
        assertEquals("清单更新时提示可更新",
                "可更新 v1.0.1", SettingsPage.pluginPadValue(false, false, 0, "", "1.0.1", ""));
        assertEquals("下载中显示进度",
                "下载中 42%", SettingsPage.pluginPadValue(false, true, 42, "", "1.0.1", ""));
        assertEquals("检查中…", SettingsPage.pluginPadValue(true, false, 0, "", "1.0.1", ""));
        assertEquals("失败优先显示失败",
                "更新失败", SettingsPage.pluginPadValue(false, false, 0, "1.0.0", "1.0.1", "网络不可用"));

        assertEquals("内置版", SettingsPage.pluginResetValue(false, ""));
        assertEquals("插件 v1.0.1", SettingsPage.pluginResetValue(true, "1.0.1"));
    }

    /* ---------------- 虚拟按键：激进档 A/B 与窄屏自适应 ---------------- */

    private static float f(VirtualPadInput pad, String name) throws Exception {
        Field field = VirtualPadInput.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getFloat(pad);
    }

    private static void setInt(VirtualPadInput pad, String name, int value) throws Exception {
        Field field = VirtualPadInput.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setInt(pad, value);
    }

    private static VirtualPadInput stickPad(int w, int h, float density) {
        VirtualPadInput pad = new VirtualPadInput();
        pad.setMode(VirtualPadInput.MODE_JOYSTICK);
        pad.updateLayout(w, h, density, 0, 0, 0, 0);
        return pad;
    }

    @Test public void abRadiiUseAggressiveTierOnWideScreens() throws Exception {
        VirtualPadInput pad = stickPad(2400, 1080, 2.625f);
        float unit = 1080f / 720f;
        assertEquals("A 半径 120u", 120f * unit, f(pad, "confirmR"), 0.6f);
        assertEquals("B 半径 108u", 108f * unit, f(pad, "secondR"), 0.6f);
        float gap = (f(pad, "confirmX") - f(pad, "confirmR")) - (f(pad, "secondX") + f(pad, "secondR"));
        assertTrue("A/B 之间至少留 SECOND_GAP(16u)", gap >= 16f * unit - 0.6f);
        assertTrue("A 不越出右边缘", f(pad, "confirmX") + f(pad, "confirmR") <= 2400f);
        assertFalse("A 不压摇杆区", pad.stickArea(f(pad, "confirmX"), f(pad, "confirmY")));
        assertFalse("B 不压摇杆区", pad.stickArea(f(pad, "secondX"), f(pad, "secondY")));
    }

    @Test public void abStaysAggressiveOnFourThreeScreen() throws Exception {
        /* 4:3 横屏仍用满 120u / 108u，不触发缩回。 */
        VirtualPadInput pad = stickPad(960, 720, 2f);
        assertEquals("A 半径 120u", 120f, f(pad, "confirmR"), 0.1f);
        assertEquals("B 半径 108u", 108f, f(pad, "secondR"), 0.1f);
    }

    @Test public void abShrinksOnNarrowScreenWithoutTouchingStick() throws Exception {
        VirtualPadInput pad = stickPad(800, 720, 2f);
        float cR = f(pad, "confirmR");
        float sR = f(pad, "secondR");
        assertTrue("窄屏必须缩回", cR < 120f && sR < 108f);
        assertTrue("缩回后仍保持比例", Math.abs(cR / sR - 120f / 108f) < 0.05f);
        float stickRight = f(pad, "dpadCx") + f(pad, "joyR") + f(pad, "joySlop");
        float bLeft = f(pad, "secondX") - sR;
        assertTrue("B 左缘至少让出 16u 给摇杆区，实测 " + (bLeft - stickRight),
                bLeft >= stickRight + 16f - 0.5f);
    }

    /* ---------------- 虚拟按键：摇杆指针锁定 ---------------- */

    private static int[] keysFor(VirtualPadInput pad, int pointerId, float x, float y) throws Exception {
        Method method = VirtualPadInput.class.getDeclaredMethod("keysForPointer",
                int.class, float.class, float.class);
        method.setAccessible(true);
        return (int[]) method.invoke(pad, pointerId, x, y);
    }

    @Test public void lockedStickPointerKeepsDirectionAfterLeavingBase() throws Exception {
        VirtualPadInput pad = stickPad(1280, 720, 2f);
        float cx = f(pad, "dpadCx");
        float cy = f(pad, "dpadCy");
        float far = f(pad, "joyR") + f(pad, "joySlop") + 400f;
        assertFalse("未锁定的指针出圈不再算摇杆", pad.stickArea(cx + far, cy));

        setInt(pad, "stickPointerId", 7);
        int[] locked = keysFor(pad, 7, cx + far, cy);
        assertEquals("锁定后滑出底盘仍继续出方向", 1, locked.length);
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, locked[0]);

        int[] other = keysFor(pad, 8, cx + far, cy);
        assertEquals("别的指针在圈外不触发摇杆", 0, other.length);

        setInt(pad, "stickPointerId", -1);
        assertEquals("解锁后圈外不再出方向", 0, keysFor(pad, 7, cx + far, cy).length);
    }

    @Test public void lockedStickPointerStillFollowsAngleAndClampsKnob() throws Exception {
        VirtualPadInput pad = stickPad(1280, 720, 2f);
        float cx = f(pad, "dpadCx");
        float cy = f(pad, "dpadCy");
        float far = f(pad, "joyR") + 500f;
        setInt(pad, "stickPointerId", 3);
        int[] up = keysFor(pad, 3, cx, cy - far);
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, up[0]);
        int[] left = keysFor(pad, 3, cx - far, cy);
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, left[0]);

        Field field = VirtualPadInput.class.getDeclaredField("stickPoint");
        field.setAccessible(true);
        float[] point = (float[]) field.get(pad);
        float dx = point[0] - cx;
        float dy = point[1] - cy;
        float r = (float) Math.sqrt(dx * dx + dy * dy);
        assertEquals("杆头视觉停在底盘边缘", f(pad, "joyR"), r, 0.5f);
    }

    @Test public void pointerLockResetsWithModeAndLayout() throws Exception {
        VirtualPadInput pad = stickPad(1280, 720, 2f);
        setInt(pad, "stickPointerId", 5);
        pad.setMode(VirtualPadInput.MODE_DPAD);
        pad.setMode(VirtualPadInput.MODE_JOYSTICK);
        assertEquals("切模式要清掉锁定的指针", 0,
                keysFor(pad, 5, f(pad, "dpadCx") + 400f, f(pad, "dpadCy")).length);
    }
}
