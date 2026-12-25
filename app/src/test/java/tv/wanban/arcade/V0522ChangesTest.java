package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Test;

import tv.wanban.core.input.Keymap;
import tv.wanban.core.input.PadLayout;
import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.service.plugin.PadLayoutParser;

/**
 * v0.5.2.2（Beta 测试包）：虚拟手柄改标准 Android 手柄协议（DPAD_* / BUTTON_A/B/X/Y /
 * L1/R1/L2/R2 / START/SELECT/BACK，显示按键由 input 声明决定）、pad-layout 布局参数包、
 * M 键连发修饰。
 */
public class V0522ChangesTest {
    private static final int W = 1280, H = 720;

    private static float f(VirtualPadInput pad, String name) throws Exception {
        Field field = VirtualPadInput.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getFloat(pad);
    }

    private static VirtualPadInput padWith(int bits) throws Exception {
        VirtualPadInput pad = new VirtualPadInput();
        Field padField = VirtualPadInput.class.getDeclaredField("pad");
        padField.setAccessible(true);
        padField.set(pad, GameMetadata.pad(bits, "A", "B", GameMetadata.SECOND_KEY_B, "START"));
        Field enabled = VirtualPadInput.class.getDeclaredField("enabled");
        enabled.setAccessible(true);
        enabled.setBoolean(pad, true);
        Field gameId = VirtualPadInput.class.getDeclaredField("gameId");
        gameId.setAccessible(true);
        gameId.set(pad, "test");
        pad.updateLayout(W, H, 2f, 0, 0, 0, 0);
        return pad;
    }

    private static final class Collect implements VirtualPadInput.Sink {
        final List<String> events = new ArrayList<>();

        @Override public void onVirtualKey(int keyCode, boolean down) {
            events.add((down ? "D" : "U") + keyCode);
        }
    }

    private static boolean down(VirtualPadInput pad, int pointer, float x, float y, long now,
                                VirtualPadInput.Sink sink) throws Exception {
        Method method = VirtualPadInput.class.getDeclaredMethod("touchDown",
                int.class, float.class, float.class, long.class, VirtualPadInput.Sink.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(pad, pointer, x, y, now, sink);
    }

    private static boolean up(VirtualPadInput pad, int pointer, long now,
                              VirtualPadInput.Sink sink) throws Exception {
        Method method = VirtualPadInput.class.getDeclaredMethod("touchUp",
                int.class, long.class, VirtualPadInput.Sink.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(pad, pointer, now, sink);
    }

    private static boolean visible(VirtualPadInput pad) throws Exception {
        Method method = VirtualPadInput.class.getDeclaredMethod("isVisible");
        method.setAccessible(true);
        return (Boolean) method.invoke(pad);
    }

    private static int[] keysAt(VirtualPadInput pad, float x, float y) throws Exception {
        Method method = VirtualPadInput.class.getDeclaredMethod("keysAt", float.class, float.class);
        method.setAccessible(true);
        return (int[]) method.invoke(pad, x, y);
    }

    @SuppressWarnings("unchecked")
    private static Set<Integer> turboKeys(VirtualPadInput pad) throws Exception {
        Field field = VirtualPadInput.class.getDeclaredField("turboKeys");
        field.setAccessible(true);
        return new HashSet<>((Set<Integer>) field.get(pad));
    }

    /* ---------------- 标准 Android 手柄协议键码 ---------------- */

    @Test public void virtualPadEmitsStandardAndroidGamepadKeyCodes() throws Exception {
        VirtualPadInput pad = padWith(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM
                | GameMetadata.PAD_SECOND | GameMetadata.PAD_X | GameMetadata.PAD_Y
                | GameMetadata.PAD_L1 | GameMetadata.PAD_R1 | GameMetadata.PAD_L2 | GameMetadata.PAD_R2
                | GameMetadata.PAD_START | GameMetadata.PAD_SELECT | GameMetadata.PAD_BACK);
        int[][] expected = {
                {KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
                        KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
                        KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
                        KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
                        KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
                        KeyEvent.KEYCODE_BACK}
        };
        String[] xs = {"confirmX", "secondX", "xBtnX", "yBtnX", "l1X", "r1X", "l2X", "r2X",
                "startX", "selectX", "backX"};
        String[] ys = {"confirmY", "secondY", "xBtnY", "yBtnY", "l1Y", "r1Y", "l2Y", "r2Y",
                "startY", "selectY", "backY"};
        for (int i = 0; i < xs.length; i++) {
            Collect sink = new Collect();
            int pointer = 100 + i;
            boolean consumed = down(pad, pointer, f(pad, xs[i]), f(pad, ys[i]), 1000 + i, sink);
            assertTrue("按键应命中：" + xs[i], consumed);
            up(pad, pointer, 1001 + i, sink);
            assertEquals("标准键码：" + xs[i],
                    Arrays.asList("D" + expected[0][i], "U" + expected[0][i]), sink.events);
        }
        /* 方向键仍发 DPAD_* */
        Collect sink = new Collect();
        int pointer = 200;
        assertTrue(down(pad, pointer, f(pad, "dpadCx"), f(pad, "dpadCy") - f(pad, "arm"), 2000, sink));
        up(pad, pointer, 2001, sink);
        assertEquals(Arrays.asList("D" + KeyEvent.KEYCODE_DPAD_UP, "U" + KeyEvent.KEYCODE_DPAD_UP),
                sink.events);
    }

    @Test public void onlyDeclaredKeysAreHittable() throws Exception {
        /* 只声明 A / B：X / Y / 肩键 / BACK 位置不产生键，M 键仍可用（A/B 可连发）。 */
        VirtualPadInput pad = padWith(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND);
        assertTrue(visible(pad));
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, keysAt(pad, f(pad, "confirmX"), f(pad, "confirmY"))[0]);
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, keysAt(pad, f(pad, "secondX"), f(pad, "secondY"))[0]);
        assertEquals("未声明 X 不响应", 0, keysAt(pad, f(pad, "xBtnX"), f(pad, "xBtnY")).length);
        assertEquals("未声明 L1 不响应", 0, keysAt(pad, f(pad, "l1X"), f(pad, "l1Y")).length);
        assertEquals("未声明 BACK 不响应", 0, keysAt(pad, f(pad, "backX"), f(pad, "backY")).length);

        /* 只有方向键：M 键连发修饰无意义，不响应。 */
        VirtualPadInput dpadOnly = padWith(GameMetadata.PAD_DPAD);
        Collect sink = new Collect();
        assertFalse("没有可连发键时 M 不出现",
                down(dpadOnly, 1, f(dpadOnly, "turboX"), f(dpadOnly, "turboY"), 100, sink));
        assertFalse("没有声明按键时不显示虚拟手柄",
                visible(padWith(0)));

        /* 声明了 BACK 才响应，并发标准返回键。 */
        VirtualPadInput withBack = padWith(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_BACK);
        Collect back = new Collect();
        assertTrue(down(withBack, 2, f(withBack, "backX"), f(withBack, "backY"), 100, back));
        up(withBack, 2, 101, back);
        assertEquals(Arrays.asList("D" + KeyEvent.KEYCODE_BACK, "U" + KeyEvent.KEYCODE_BACK),
                back.events);
    }

    @Test public void inputDeclarationDrivesPadKeys() throws Exception {
        assertEquals("button.x", InputActions.BUTTON_X);
        assertTrue(InputActions.isKnown("button.x"));
        assertTrue(InputActions.isKnown("button.l2"));
        assertTrue(InputActions.isPadKey("back"));
        assertFalse(InputActions.isPadKey("button.x"));

        InputSpec explicit = InputSpec.builder("demo")
                .actions(InputActions.MOVE_UP, InputActions.CONFIRM, InputActions.BUTTON_X, InputActions.BUTTON_L1)
                .buttons("dpad", "a", "x", "l1")
                .build();
        assertEquals(new HashSet<>(Arrays.asList("dpad", "a", "x", "l1")), explicit.buttons());
        assertEquals(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM | GameMetadata.PAD_X
                | GameMetadata.PAD_L1, explicit.padBits());

        /* 旧清单没写 buttons：由 actions 推导，保持既有显示不变。 */
        InputSpec derived = InputSpec.builder("legacy")
                .actions(InputActions.MOVE_UP, InputActions.CONFIRM, InputActions.SECONDARY, InputActions.PAUSE)
                .build();
        assertEquals(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND
                | GameMetadata.PAD_START, derived.padBits());

        /* 清单 input.buttons：显式声明 X / LB / BACK */
        Map<String, Object> raw = MiniJson.parseObject(
                "{\"actions\":[\"confirm\"],\"buttons\":[\"a\",\"x\",\"l1\",\"back\"]}");
        List<String> warnings = new ArrayList<>();
        InputSpec parsed = SourceIndex.buildInput(raw, warnings, "demo");
        assertNotNull(parsed);
        assertTrue(parsed.hasButton("back"));
        assertEquals(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_X | GameMetadata.PAD_L1
                | GameMetadata.PAD_BACK, parsed.padBits());

        /* 旧 GameMetadata.Pad 派生 buttons 与 X 键位覆盖（标准手柄 X 驱动 button.x） */
        GameMetadata meta = new GameMetadata("demo", GameMetadata.KIND_APP, "演示", "演",
                GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_IMMERSIVE, GameMetadata.NEED_CONFIRM,
                null, GameMetadata.pad(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM
                        | GameMetadata.PAD_X, "A"));
        InputSpec fromMeta = InputSpec.fromMetadata(meta);
        assertTrue(fromMeta.hasButton("dpad") && fromMeta.hasButton("x"));
        assertEquals(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM | GameMetadata.PAD_X,
                fromMeta.padBits());
        assertEquals(InputActions.BUTTON_X, Keymap.tokenFor(fromMeta, KeyEvent.KEYCODE_BUTTON_X, true));
        assertEquals(KeyEvent.KEYCODE_BUTTON_X,
                Keymap.legacyCode(fromMeta, InputActions.BUTTON_X));
        /* 未声明 X 的普通游戏：标准手柄 X 仍按默认表是 menu（大厅行为不变） */
        assertEquals(InputActions.MENU,
                Keymap.tokenFor(InputSpec.fallback("plain"), KeyEvent.KEYCODE_BUTTON_X, true));
    }

    /* ---------------- M 键连发修饰 ---------------- */

    @Test public void turboModifierTogglesPerKeyAndPulsesAtSevenAndHalfHertz() throws Exception {
        VirtualPadInput pad = padWith(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND);
        Collect sink = new Collect();
        long t = 10000;
        /* 按住 M 点 A：开启 A 连发，且这一下不向游戏出 A */
        assertTrue(down(pad, 1, f(pad, "turboX"), f(pad, "turboY"), t, sink));
        assertTrue(down(pad, 2, f(pad, "confirmX"), f(pad, "confirmY"), t + 50, sink));
        up(pad, 2, t + 60, sink);
        assertTrue("开/关连发的那一下不产生按键事件", sink.events.isEmpty());
        assertTrue(turboKeys(pad).contains(KeyEvent.KEYCODE_BUTTON_A));
        up(pad, 1, t + 100, sink);

        /* 按住 A：立刻按下，之后每 133ms 一个通断周期（前半按下、后半松开） */
        long start = t + 200;
        assertTrue(down(pad, 3, f(pad, "confirmX"), f(pad, "confirmY"), start, sink));
        assertEquals(Arrays.asList("D" + KeyEvent.KEYCODE_BUTTON_A), sink.events);
        pad.tick(start + VirtualPadInput.TURBO_PERIOD_MS / 2 + 5, sink);
        assertEquals("半周期后松开", "U" + KeyEvent.KEYCODE_BUTTON_A, sink.events.get(1));
        pad.tick(start + VirtualPadInput.TURBO_PERIOD_MS + 5, sink);
        assertEquals("一个周期后再按下", "D" + KeyEvent.KEYCODE_BUTTON_A, sink.events.get(2));
        up(pad, 3, start + 180, sink);
        assertEquals("按下半周期抬手补发抬起", "U" + KeyEvent.KEYCODE_BUTTON_A, sink.events.get(3));
        assertEquals(4, sink.events.size());
        assertFalse("抬手后 tick 不再产生事件",
                pad.tick(start + VirtualPadInput.TURBO_PERIOD_MS * 3 / 2 + 5, sink));
        assertEquals(4, sink.events.size());

        /* 双击 M 清空全部连发 */
        long t2 = 20000;
        assertTrue(down(pad, 4, f(pad, "turboX"), f(pad, "turboY"), t2, sink));
        up(pad, 4, t2 + 30, sink);
        assertTrue(down(pad, 5, f(pad, "turboX"), f(pad, "turboY"), t2 + 100, sink));
        assertTrue("双击 M 清空连发", turboKeys(pad).isEmpty());
        up(pad, 5, t2 + 130, sink);
    }

    @SuppressWarnings("unchecked")
    private static void addTurbo(VirtualPadInput pad, int key) throws Exception {
        Field field = VirtualPadInput.class.getDeclaredField("turboKeys");
        field.setAccessible(true);
        ((Set<Integer>) field.get(pad)).add(key);
    }

    @SuppressWarnings("unchecked")
    @Test public void coreDeclaredTurboKeyIsNotPulsedTwice() throws Exception {
        VirtualPadInput pad = padWith(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND);
        Field core = VirtualPadInput.class.getDeclaredField("coreTurbo");
        core.setAccessible(true);
        ((Set<Integer>) core.get(pad)).add(KeyEvent.KEYCODE_BUTTON_B);
        addTurbo(pad, KeyEvent.KEYCODE_BUTTON_B);

        Collect sink = new Collect();
        long t = 5000;
        assertTrue(down(pad, 1, f(pad, "secondX"), f(pad, "secondY"), t, sink));
        assertEquals(Arrays.asList("D" + KeyEvent.KEYCODE_BUTTON_B), sink.events);
        assertFalse("input.turbo.core 声明的键由核心帧翻转，本类不再脉冲", pad.tick(t + 71, sink));
        assertEquals(1, sink.events.size());
        up(pad, 1, t + 100, sink);
        assertEquals("U" + KeyEvent.KEYCODE_BUTTON_B, sink.events.get(1));
    }

    @Test public void turboPresetComesFromGameDeclarationNotGameKind() throws Exception {
        /* 同类 KIN_APP 游戏：声明了 turbo.default 才带默认连发，没声明就为空。 */
        GameMetadata declared = new GameMetadata("app.turbo", GameMetadata.KIND_APP, "连发小应用", "连",
                GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_IMMERSIVE, GameMetadata.NEED_CONFIRM,
                null, GameMetadata.pad(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND,
                        "A", "B", GameMetadata.SECOND_KEY_B, "", "b", "b"));
        assertTrue(declared.pad.turboDefault.contains("b"));
        assertTrue(declared.pad.turboCore.contains("b"));
        InputSpec fromMeta = InputSpec.fromMetadata(declared);
        assertTrue(fromMeta.turboDefault().contains("b"));
        assertTrue(fromMeta.turboCore().contains("b"));

        GameMetadata plain = new GameMetadata("app.plain", GameMetadata.KIND_APP, "普通小应用", "普",
                GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_IMMERSIVE, GameMetadata.NEED_CONFIRM,
                null, GameMetadata.pad(GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND,
                        "A", "B", GameMetadata.SECOND_KEY_B, ""));
        assertTrue(plain.pad.turboDefault.isEmpty());
        assertTrue(plain.pad.turboCore.isEmpty());

        /* 分发清单 input.turbo 解析：未知键名丢弃。 */
        Map<String, Object> raw = MiniJson.parseObject(
                "{\"actions\":[\"confirm\",\"secondary\"],\"turbo\":{\"default\":[\"b\",\"bogus\"],\"core\":[\"b\"]}}");
        InputSpec parsed = SourceIndex.buildInput(raw, new ArrayList<>(), "demo");
        assertNotNull(parsed);
        assertEquals(new HashSet<>(Arrays.asList("b")), parsed.turboDefault());
        assertEquals(new HashSet<>(Arrays.asList("b")), parsed.turboCore());
    }

    @Test public void turboOnlyAppliesToDeclaredFaceAndShoulderKeys() throws Exception {
        assertEquals(133L, VirtualPadInput.TURBO_PERIOD_MS);
        assertTrue(VirtualPadInput.isTurboCapable(KeyEvent.KEYCODE_BUTTON_A));
        assertTrue(VirtualPadInput.isTurboCapable(KeyEvent.KEYCODE_BUTTON_R2));
        assertFalse("方向键不能开连发", VirtualPadInput.isTurboCapable(KeyEvent.KEYCODE_DPAD_UP));
        assertFalse("START 不能开连发", VirtualPadInput.isTurboCapable(KeyEvent.KEYCODE_BUTTON_START));
    }

    /* ---------------- pad-layout 布局参数包 ---------------- */

    @Test public void padLayoutParserAcceptsElementsAndSkipsBadOnes() {
        String json = "{\"version\":1,\"name\":\"测试布局\",\"elements\":{"
                + "\"a\":{\"anchor\":\"right-bottom\",\"x\":160,\"y\":180,\"size\":110},"
                + "\"m\":{\"anchor\":\"center-top\",\"x\":0,\"y\":80,\"size\":40},"
                + "\"back\":{\"anchor\":\"right-top\",\"x\":260,\"y\":220},"
                + "\"bogus\":{\"x\":10,\"y\":10},"
                + "\"b\":{\"anchor\":\"nope\",\"x\":10,\"y\":10}"
                + "}}";
        List<String> warnings = new ArrayList<>();
        PadLayout layout = PadLayoutParser.parse(json, warnings);
        assertNotNull(layout);
        assertEquals("测试布局", layout.name);
        assertNotNull(layout.element("a"));
        assertEquals(110f, layout.element("a").size, 0.001f);
        assertEquals(48f, layout.element("back").size, 0.001f);
        assertNull(layout.element("b"));
        assertNull(layout.element("bogus"));
        assertTrue(warnings.size() >= 2);

        assertNull("版本不对整份拒收", PadLayoutParser.parse("{\"version\":2,\"elements\":{}}"));
        assertNull(PadLayoutParser.parse("{oops"));
        assertNull("没有可用元素回退内置",
                PadLayoutParser.parse("{\"version\":1,\"elements\":{\"a\":{\"x\":\"bad\"}}}"));
    }

    @Test public void padLayoutOverridesPositionsAndSizes() throws Exception {
        VirtualPadInput pad = padWith(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM
                | GameMetadata.PAD_SECOND | GameMetadata.PAD_X);
        PadLayout layout = PadLayoutParser.parse("{\"version\":1,\"elements\":{"
                + "\"a\":{\"anchor\":\"right-bottom\",\"x\":160,\"y\":180,\"size\":110},"
                + "\"dpad\":{\"anchor\":\"left-bottom\",\"x\":200,\"y\":210,\"size\":90,\"arm\":95},"
                + "\"m\":{\"anchor\":\"center-top\",\"x\":0,\"y\":90,\"size\":40}"
                + "}}");
        assertNotNull(layout);
        pad.setLayout(layout);
        pad.updateLayout(W, H, 2f, 0, 0, 0, 0);
        float inset = 0.06f * H; /* unit = 720/720 = 1，短边 6% inset */
        assertEquals("A 按右边锚点定位", W - inset - 160f, f(pad, "confirmX"), 0.5f);
        assertEquals("A 按底边锚点定位", H - inset - 180f, f(pad, "confirmY"), 0.5f);
        assertEquals("A 半径来自布局包", 110f, f(pad, "confirmR"), 0.5f);
        assertEquals("十字键按左边锚点定位", inset + 200f, f(pad, "dpadCx"), 0.5f);
        assertEquals(H - inset - 210f, f(pad, "dpadCy"), 0.5f);
        assertEquals("十字键单键尺寸来自布局包", 90f, f(pad, "keySize"), 0.5f);
        assertEquals("十字键臂长来自布局包", 95f, f(pad, "arm"), 0.5f);
        assertEquals("M 键位置来自布局包", W / 2f, f(pad, "turboX"), 0.5f);
        assertEquals(inset + 90f, f(pad, "turboY"), 0.5f);
        assertEquals(40f, f(pad, "turboR"), 0.5f);
        assertTrue("B 仍排在 A 左侧", f(pad, "secondX") < f(pad, "confirmX"));
        assertEquals("命中随布局包走", KeyEvent.KEYCODE_BUTTON_A,
                keysAt(pad, f(pad, "confirmX"), f(pad, "confirmY"))[0]);

        /* 传 null 回到全内置布局 */
        pad.setLayout(null);
        pad.updateLayout(W, H, 2f, 0, 0, 0, 0);
        assertTrue(f(pad, "confirmX") > W - inset - 200f);
    }

    /* ---------------- 设置 › 扩展与插件：布局包行 ---------------- */

    @Test public void settingsExposeLayoutPluginRows() {
        assertEquals(5, SettingsPage.PLUGIN_ROW_COUNT);
        assertEquals("虚拟手柄布局", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_LAYOUT));
        assertEquals("恢复内置布局", SettingsPage.pluginRowTitle(SettingsPage.PLUGIN_ROW_LAYOUT_RESET));
        assertTrue(SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_LAYOUT));
        assertTrue(SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_LAYOUT_RESET));
        assertFalse("模拟器核心仍为占位", SettingsPage.pluginRowEnabled(SettingsPage.PLUGIN_ROW_CORE));

        assertEquals("内置版", SettingsPage.pluginLayoutValue(false, false, 0, "", "", ""));
        assertEquals("可更新 v1.0.0",
                SettingsPage.pluginLayoutValue(false, false, 0, "", "1.0.0", ""));
        assertEquals("插件 v1.0.0",
                SettingsPage.pluginLayoutValue(false, false, 0, "1.0.0", "1.0.0", ""));
        assertEquals("可更新 v1.0.1",
                SettingsPage.pluginLayoutValue(false, false, 0, "1.0.0", "1.0.1", ""));
        assertEquals("下载中 42%",
                SettingsPage.pluginLayoutValue(false, true, 42, "", "1.0.0", ""));
        assertEquals("检查中…",
                SettingsPage.pluginLayoutValue(true, false, 0, "", "1.0.0", ""));
        assertEquals("更新失败",
                SettingsPage.pluginLayoutValue(false, false, 0, "1.0.0", "1.0.1", "网络不可用"));
        assertEquals("内置版", SettingsPage.pluginLayoutResetValue(false, ""));
        assertEquals("插件 v1.0.0", SettingsPage.pluginLayoutResetValue(true, "1.0.0"));
    }

    /* ---------------- v0.6：layout v2 多样式 + 顶部切换键 ---------------- */

    private static final String V2_LAYOUT = "{\"version\":2,\"name\":\"双样式\",\"styles\":["
            + "{\"id\":\"stick\",\"name\":\"左摇杆\",\"mode\":\"stick\",\"elements\":{"
            + "\"stick\":{\"anchor\":\"left-bottom\",\"x\":180,\"y\":200,\"size\":130,\"thumb\":56}}},"
            + "{\"id\":\"dpad\",\"name\":\"方向键\",\"mode\":\"dpad\",\"elements\":{"
            + "\"dpad\":{\"anchor\":\"left-bottom\",\"x\":180,\"y\":200,\"size\":96,\"arm\":100}}},"
            + "{\"id\":\"bad\",\"mode\":\"nope\"},"
            + "{\"id\":\"stick\",\"mode\":\"dpad\"}"
            + "],\"switch\":{\"anchor\":\"center-top\",\"x\":0,\"y\":30,\"size\":28}}";

    @Test public void padLayoutV2ParsesStylesAndIgnoresBadOnes() {
        List<String> warnings = new ArrayList<>();
        PadLayout layout = PadLayoutParser.parse(V2_LAYOUT, warnings);
        assertNotNull(layout);
        assertEquals(2, layout.styleCount());
        assertEquals("stick", layout.style(0).id);
        assertTrue("第一套样式默认左摇杆", layout.style(0).isStick());
        assertEquals("dpad", layout.style(1).id);
        assertNotNull(layout.switchElement);
        assertEquals(28f, layout.switchElement.size, 0.001f);
        assertTrue("坏样式 / 重复 id 被跳过并记 warning", warnings.size() >= 2);

        /* 只有一套样式的 v2 合法；没有可用样式仍整份拒收。 */
        assertNotNull(PadLayoutParser.parse(
                "{\"version\":2,\"styles\":[{\"id\":\"only\",\"mode\":\"dpad\"}]}"));
        assertNull(PadLayoutParser.parse("{\"version\":2,\"styles\":[]}"));
        assertNull(PadLayoutParser.parse("{\"version\":2,\"styles\":[{\"id\":\"x\",\"mode\":\"bad\"}]}"));

        /* 旧 v1 单布局自动展开成「左摇杆 / 方向键」两套样式，共用同一份元素表。 */
        PadLayout v1 = PadLayoutParser.parse("{\"version\":1,\"elements\":{\"a\":{\"x\":100,\"y\":100,\"size\":80}}}");
        assertNotNull(v1);
        assertEquals(2, v1.styleCount());
        assertEquals("stick", v1.style(0).id);
        assertEquals("dpad", v1.style(1).id);
        assertEquals(80f, v1.style(1).element("a").size, 0.001f);
    }

    @Test public void switchKeyCyclesStylesAndPersistsSelection() throws Exception {
        VirtualPadInput pad = padWith(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM);
        PadLayout layout = PadLayoutParser.parse(V2_LAYOUT);
        final String[] saved = new String[]{null};
        pad.setStyleListener(new VirtualPadInput.StyleListener() {
            @Override public void onStyleChanged(String styleId) { saved[0] = styleId; }
        });
        pad.setLayout(layout);
        pad.updateLayout(W, H, 2f, 0, 0, 0, 0);
        assertEquals("默认第一套样式 = 左摇杆", VirtualPadInput.MODE_JOYSTICK, pad.mode());
        assertEquals("stick", pad.styleId());
        assertEquals("切换键位置来自布局包", W / 2f, f(pad, "switchX"), 0.5f);
        assertEquals(0.06f * H + 30f, f(pad, "switchY"), 0.5f);
        assertEquals(28f, f(pad, "switchR"), 0.5f);

        Collect sink = new Collect();
        long t = 1000;
        assertTrue("点到顶部切换键", down(pad, 1, f(pad, "switchX"), f(pad, "switchY"), t, sink));
        assertTrue("切换不出游戏按键", sink.events.isEmpty());
        assertEquals(VirtualPadInput.MODE_DPAD, pad.mode());
        assertEquals("dpad", pad.styleId());
        assertEquals("选中样式回调给宿主落盘", "dpad", saved[0]);
        up(pad, 1, t + 10, sink);

        float dpadCx = f(pad, "dpadCx"), dpadCy = f(pad, "dpadCy");
        assertEquals("切换后方向键立即按 dpad 样式响应", KeyEvent.KEYCODE_DPAD_UP,
                keysAt(pad, dpadCx, dpadCy - f(pad, "arm"))[0]);

        t += 100;
        assertTrue(down(pad, 2, f(pad, "switchX"), f(pad, "switchY"), t, sink));
        assertEquals("再点回到左摇杆", "stick", pad.styleId());
        assertEquals(VirtualPadInput.MODE_JOYSTICK, pad.mode());
        up(pad, 2, t + 10, sink);

        /* 落盘的样式 id 在重新进游戏 / 重新应用布局时仍生效。 */
        VirtualPadInput restored = padWith(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM);
        restored.setPreferredStyleId("dpad");
        restored.setLayout(layout);
        restored.updateLayout(W, H, 2f, 0, 0, 0, 0);
        assertEquals("dpad", restored.styleId());
        assertEquals(VirtualPadInput.MODE_DPAD, restored.mode());
    }

    @Test public void singleStyleLayoutDrawsNoSwitchKey() throws Exception {
        VirtualPadInput pad = padWith(GameMetadata.PAD_CONFIRM);
        PadLayout single = PadLayoutParser.parse(
                "{\"version\":2,\"styles\":[{\"id\":\"only\",\"mode\":\"dpad\",\"elements\":{}}]}");
        assertNotNull(single);
        pad.setLayout(single);
        pad.updateLayout(W, H, 2f, 0, 0, 0, 0);
        Collect sink = new Collect();
        float x = W / 2f, y = 0.06f * H + 36f;
        assertFalse("只有一套样式时顶部切换键不出现", down(pad, 1, x, y, 100, sink));
        assertFalse("cycleStyle 也只有多样式才生效", pad.cycleStyle(120, sink));
        assertEquals("only", pad.styleId());
    }

    private static String readSource(String relative) throws Exception {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + relative);
            if (f.exists()) {
                return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            }
        }
        throw new IllegalStateException("missing " + relative);
    }

    @Test public void turboVisualKeepsMOnRingAndOnlyADotOnTurboKeys() throws Exception {
        String src = readSource("src/main/java/tv/wanban/core/input/VirtualPadInput.java");
        String drawTurbo = src.substring(src.indexOf("private void drawTurbo("),
                src.indexOf("private void drawStick("));
        assertTrue("M 键外圈在任一键开连发时仍用提示色区分",
                drawTurbo.contains("any ? TURBO_MARK : EDGE"));
        assertFalse("旧「连」字角标已删除", src.contains("turboBadge"));

        String button = src.substring(src.indexOf("private void button("),
                src.indexOf("private void turboDot("));
        assertTrue("连发按键不换色，只加小点", button.contains("turboDot(c, cx, cy, r)"));
        String dot = src.substring(src.indexOf("private void turboDot("),
                src.indexOf("private void label("));
        assertTrue("小点用提示色且尺寸很小", dot.contains("TURBO_MARK") && dot.contains("r * 0.12f"));
        assertFalse("小点不带文字", dot.contains("label("));
    }
}
