package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.core.input.GamepadInput;
import tv.wanban.core.settings.SettingsScreen;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.pad.PhonePadLink;

/**
 * v0.3.0.1：TV 扫码 + 手机 H5 虚拟手柄的三条架构约束（回归护栏）。
 *
 * <ol>
 *   <li>手机手柄注入后写的就是 {@link GamepadInput} 同一份状态：setButton 后 isDown 生效、
 *       setLeftAxis 后 movementX/movementY 生效、和实体手柄共用同一套 Button 枚举；</li>
 *   <li>设置页「手机手柄」行紧跟版本号行、行总数正确、点击映射到 ACTION_OPEN_PHONE_PAD；</li>
 *   <li>暂停面板左下角格位是手机手柄入口，且与「按键样式」格不冲突。</li>
 * </ol>
 *
 * <p>只测纯逻辑、常量与源码语义断言，不依赖 Android 运行时。
 */
public class V0301PhonePadTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";

    private static String read(String path) {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + path);
            if (f.exists()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到方法：" + signature, start >= 0);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("方法没有闭合：" + signature);
    }

    private static int count(String source, String needle) {
        int n = 0;
        int at = source.indexOf(needle);
        while (at >= 0) {
            n++;
            at = source.indexOf(needle, at + needle.length());
        }
        return n;
    }

    /* ================= 约束一：手机手柄 = GamepadInput 同一状态 ================= */

    @Test public void phonePadButtonInjectionLandsInTheSameGamepadState() {
        GamepadInput input = new GamepadInput();
        assertFalse("注入前 A 键不该是按下状态", input.isDown(GamepadInput.Button.A));

        input.setButton(GamepadInput.Button.A, true);
        assertTrue("setButton 之后 isDown 必须立刻生效", input.isDown(GamepadInput.Button.A));
        assertFalse("没注入的 B 键不受影响", input.isDown(GamepadInput.Button.B));

        input.setButton(GamepadInput.Button.A, false);
        assertFalse("抬起之后必须回到未按下", input.isDown(GamepadInput.Button.A));

        /* 方向键走同一张 Button 表的 DPAD_* 成员，不是另开一套手机专用状态。 */
        input.setButton(GamepadInput.Button.DPAD_LEFT, true);
        assertTrue(input.isDown(GamepadInput.Button.DPAD_LEFT));
        input.reset();
        assertFalse("reset 会清掉手机注入的按键", input.isDown(GamepadInput.Button.DPAD_LEFT));
    }

    @Test public void phonePadAxisInjectionDrivesMovement() {
        GamepadInput input = new GamepadInput();
        assertEquals("初始没有位移", 0f, input.movementX(), 0.0001f);

        input.setLeftAxis(0.75f, -0.5f);
        assertEquals("setLeftAxis 之后 movementX 生效", 0.75f, input.movementX(), 0.0001f);
        assertEquals("setLeftAxis 之后 movementY 生效", -0.5f, input.movementY(), 0.0001f);

        /* 摇杆原始值超界时按实体手柄同样的规则夹到 ±1。 */
        input.setLeftAxis(3f, -3f);
        assertEquals(1f, input.movementX(), 0.0001f);
        assertEquals(-1f, input.movementY(), 0.0001f);

        input.setLeftAxis(0f, 0f);
        assertEquals("回中之后位移归零", 0f, input.movementX(), 0.0001f);
        assertEquals(0f, input.movementY(), 0.0001f);
    }

    @Test public void phonePadAndPhysicalPadShareTheSameButtonEnum() {
        /* 手机语义键 → 手柄键码 → GamepadInput.Button，全链路只认同一份枚举。 */
        assertEquals(GamepadInput.Button.A, GamepadInput.buttonForKeyCode(PhonePadLink.keyCodeOf("A")));
        assertEquals(GamepadInput.Button.B, GamepadInput.buttonForKeyCode(PhonePadLink.keyCodeOf("B")));
        assertEquals(GamepadInput.Button.LB, GamepadInput.buttonForKeyCode(PhonePadLink.keyCodeOf("lb")));
        assertEquals(GamepadInput.Button.START, GamepadInput.buttonForKeyCode(PhonePadLink.keyCodeOf("START")));
        assertEquals(GamepadInput.Button.DPAD_UP, GamepadInput.buttonForKeyCode(PhonePadLink.keyCodeOf("DPAD_UP")));

        /* 每个手机语义键都必须落到枚举里，不能落空 —— 落空就意味着有旁路映射。 */
        String[] semantics = {"A", "B", "X", "Y", "LB", "RB", "LT", "RT", "L3", "R3",
                "START", "SELECT", "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT"};
        for (String semantic : semantics) {
            int keyCode = PhonePadLink.keyCodeOf(semantic);
            assertNotEquals("语义键 " + semantic + " 必须翻成手柄键码", 0, keyCode);
            assertNotNull("语义键 " + semantic + " 必须命中 Button 枚举",
                    GamepadInput.buttonForKeyCode(keyCode));
        }
        assertEquals("未知语义不映射", 0, PhonePadLink.keyCodeOf("NOPE"));
    }

    @Test public void phonePadInjectionGoesThroughGamepadInputOnly() {
        String source = read(ARCADE_VIEW);
        String key = methodBody(source, "private void applyPhonePadKey(int keyCode, boolean down)");
        assertTrue("按键注入必须查 Button 枚举", key.contains("GamepadInput.buttonForKeyCode("));
        assertTrue("按键注入必须写进 GamepadInput.setButton", key.contains("gamepadInput.setButton("));
        assertTrue("按键注入必须走既有 onKeyDown/onKeyUp 分发",
                key.contains("onKeyDown(") && key.contains("onKeyUp("));
        assertTrue("合成事件要标成手柄来源", key.contains("InputDevice.SOURCE_GAMEPAD"));

        String axis = methodBody(source, "private void applyPhonePadAxis(float x, float y)");
        assertTrue("摇杆注入必须写进 GamepadInput.setLeftAxis", axis.contains("gamepadInput.setLeftAxis(x, y)"));

        /* 手机手柄不得新增独立输入通道：位移量的消费点仍然只读 GamepadInput。 */
        assertTrue("位移必须从 GamepadInput 读", source.contains("gamepadInput.movementX()"));
        assertTrue(source.contains("gamepadInput.movementY()"));
        assertTrue("手机摇杆原始值只用于换设备后补写，不该散落到游戏逻辑里",
                count(source, "phonePadAxisX") <= 8);
    }

    /* ================= 约束二：设置页「手机手柄」行位置与动作 ================= */

    @Test public void phonePadRowFollowsTheVersionRow() {
        /* v0.4.2：版本号行收进「版本与更新」子页；v0.5.4.2 起首页通用行末尾追加「存储与缓存」，
         * 手机手柄紧随其后、排在它前面一行。 */
        assertEquals("手机手柄", SettingsPage.title(SettingsPage.HOME_ROW_PHONE_PAD));
        assertEquals("主题排在首页最后一行（2026-12-29 多色主题）",
                SettingsPage.HOME_ROW_COUNT - 1, SettingsPage.HOME_ROW_THEME);
        assertEquals("存储与缓存排在手机手柄后、主题前",
                SettingsPage.HOME_ROW_THEME - 1, SettingsPage.HOME_ROW_STORAGE);
        assertEquals("手机手柄排在存储与缓存前一行",
                SettingsPage.HOME_ROW_STORAGE - 1, SettingsPage.HOME_ROW_PHONE_PAD);
        assertTrue("手机手柄行排在音效/按键调试之后",
                SettingsPage.HOME_ROW_PHONE_PAD > SettingsPage.HOME_ROW_SOUND
                        && SettingsPage.HOME_ROW_PHONE_PAD > SettingsPage.HOME_ROW_KEY_DEBUG);
        assertEquals("版本信息并入「版本与更新」分类",
                "版本号 · 检查 / 下载 / 安装", SettingsPage.CATEGORY_UPDATE_DESC);
    }

    @Test public void settingsRowsStayContiguousAndCounted() {
        assertEquals("首页行总数（通用与操作 7 行：v0.5.4.2 存储与缓存 + 2026-12-29 主题）", 7, SettingsPage.HOME_ROW_COUNT);
        for (int row = 0; row < SettingsPage.HOME_ROW_COUNT; row++) {
            assertFalse("第 " + row + " 行必须有标题", SettingsPage.title(row).isEmpty());
            assertFalse("第 " + row + " 行必须有说明", SettingsPage.desc(row).isEmpty());
            assertEquals("除三个弹窗行外都是开关行",
                    row != SettingsPage.HOME_ROW_APP_ENTRY && row != SettingsPage.HOME_ROW_STORAGE
                            && row != SettingsPage.HOME_ROW_THEME,
                    SettingsPage.homeRowToggle(row));
            /* 焦点编号紧跟在左侧分类导航之后，行与焦点一一对应。 */
            assertEquals("行与焦点编号一一对应",
                    SettingsPage.CATEGORY_COUNT + row, SettingsPage.focusOfRow(row));
            assertEquals("焦点编号能还原成行",
                    row, SettingsPage.rowOfFocus(SettingsPage.focusOfRow(row)));
        }
        assertEquals("越界行没有标题", "", SettingsPage.title(SettingsPage.HOME_ROW_COUNT));
        assertEquals("4 个分类 + 7 行可聚焦", 11, SettingsPage.HOME_FOCUS_COUNT);
    }

    @Test public void phonePadRowIsASwitchInsteadOfAnAction() {
        /* v0.4.2：手机手柄仍是开关行，右侧文案走新的首页取值函数。 */
        int row = SettingsPage.HOME_ROW_PHONE_PAD;
        assertTrue("手机手柄行必须是开关行", SettingsPage.homeRowToggle(row));
        assertEquals("关闭时显示已关闭", "已关闭",
                SettingsPage.homeValue(row, false, false, false, false, SettingsPage.PHONE_PAD_IDLE));
        assertEquals("开启但未连接", "未连接",
                SettingsPage.homeValue(row, false, false, false, true, SettingsPage.PHONE_PAD_IDLE));
        assertEquals("开启并已连接", "已连接 小米15",
                SettingsPage.homeValue(row, false, false, false, true, "已连接 小米15"));

        String view = read(ARCADE_VIEW);
        String toggle = methodBody(view, "void settingsTogglePhonePad()");
        assertTrue("设置页点击要落到开关切换，而不是直接开浮层",
                toggle.contains("setPhonePadService(!phonePadServiceOn)"));
        assertFalse("设置页不再有「打开二维码」这个动作入口", toggle.contains("ACTION_OPEN_PHONE_PAD"));
        assertTrue("设置页 OK 键交给 SettingsScreen 分发",
                view.contains("settingsScreen().dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER)"));
    }

    /* ================= 约束三：暂停面板左下角手机手柄入口 ================= */

    @Test public void pausePhonePadCellSitsInTheBottomLeftCorner() {
        assertEquals("左下角格位", 6, PauseDialog.CELL_PHONE_PAD);
        assertTrue("必须在第三行（左下角）",
                PauseDialog.centerY(PauseDialog.CELL_PHONE_PAD) > PauseDialog.centerY(PauseDialog.CELL_CONTINUE));
        assertTrue("必须在最左列",
                PauseDialog.centerX(PauseDialog.CELL_PHONE_PAD) < PauseDialog.centerX(PauseDialog.CELL_CONTINUE));
        assertEquals("手机手柄", PauseDialog.label(PauseDialog.CELL_PHONE_PAD));
        assertEquals("手机手柄", PauseDialog.layout()[PauseDialog.CELL_PHONE_PAD]);
        assertEquals(PauseDialog.CELL_PHONE_PAD,
                PauseDialog.cellAt(2, 0));

        /* 电视布局也得有这个入口（配对靠电视屏幕上的二维码）。 */
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.setPad(true, false, true, false);
        assertFalse("手机手柄格在电视布局也不能是空格", dialog.isEmpty(PauseDialog.CELL_PHONE_PAD));
        assertTrue(dialog.cellEnabled(PauseDialog.CELL_PHONE_PAD));
        dialog.setPad(true, false, true, true);
        assertFalse("手机布局同样保留手机手柄格", dialog.isEmpty(PauseDialog.CELL_PHONE_PAD));
    }

    @Test public void bottomRightStyleCellIsRetired() {
        assertNotEquals(PauseDialog.CELL_PHONE_PAD, PauseDialog.CELL_PAD);
        assertEquals("右下角已是空格", "", PauseDialog.layout()[8]);
        assertEquals(PauseDialog.centerY(PauseDialog.CELL_PHONE_PAD),
                PauseDialog.centerY(8), 0.0001f);

        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.setPad(true, true, true, true);
        /* 手机手柄格的中心点必须命中自己，右下角空格不响应。 */
        assertEquals(PauseDialog.CELL_PHONE_PAD,
                dialog.itemAt(PauseDialog.centerX(PauseDialog.CELL_PHONE_PAD),
                        PauseDialog.centerY(PauseDialog.CELL_PHONE_PAD)));
        assertEquals("右下角按钮样式格已移除", -1,
                dialog.itemAt(PauseDialog.centerX(8), PauseDialog.centerY(8)));
    }

    @Test public void pausePhonePadCellOpensTheQrOverlay() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.select(PauseDialog.CELL_PHONE_PAD);
        assertEquals(PauseDialog.CELL_PHONE_PAD, dialog.selected());
        assertEquals(PauseDialog.RESULT_OPEN_PHONE_PAD, dialog.activate());

        /* 焦点从中间的「继续游戏」往左下走能落到手机手柄格上。 */
        dialog.select(PauseDialog.CELL_CONTINUE);
        dialog.move(-1, 1);
        assertEquals("左下方向键导航要能到手机手柄", PauseDialog.CELL_PHONE_PAD, dialog.selected());

        String activate = methodBody(read(ARCADE_VIEW), "private void activatePauseItem(long now)");
        assertTrue("暂停面板点击要打开扫码浮层",
                activate.contains("PauseDialog.RESULT_OPEN_PHONE_PAD")
                        && activate.contains("openPhonePad()"));
    }
}
