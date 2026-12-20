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
    private static final String ARCADE_VIEW = SRC + "ArcadeView.java";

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
        assertEquals("版本号行必须在最上面", 0, SettingsPage.ROW_VERSION);
        assertEquals("手机手柄行紧跟版本号行", SettingsPage.ROW_VERSION + 1, SettingsPage.ROW_PHONE_PAD);
        assertEquals("手机手柄", SettingsPage.title(SettingsPage.ROW_PHONE_PAD));
        assertTrue("手机手柄行靠上，排在更新/加速/音效等行之前",
                SettingsPage.ROW_PHONE_PAD < SettingsPage.ROW_UPDATE
                        && SettingsPage.ROW_PHONE_PAD < SettingsPage.ROW_ACCELERATOR
                        && SettingsPage.ROW_PHONE_PAD < SettingsPage.ROW_SOUND);
    }

    @Test public void settingsRowsStayContiguousAndCounted() {
        assertEquals("设置页行总数", 7, SettingsPage.ROW_COUNT);
        for (int row = 0; row < SettingsPage.ROW_COUNT; row++) {
            String title = SettingsPage.title(row);
            assertFalse("第 " + row + " 行必须有标题", title.isEmpty());
            /* 行序紧凑：每行的顶边都比上一行低一个行距，没有空洞。 */
            float expected = SettingsPage.rowTop(0) + row * (SettingsPage.rowTop(1) - SettingsPage.rowTop(0));
            assertEquals("第 " + row + " 行的顶边必须连续排布", expected, SettingsPage.rowTop(row), 0.0001f);
            assertEquals("命中判定要落回同一行", row, SettingsPage.rowAt(SettingsPage.rowTop(row) + 1f));
        }
        assertEquals("越界行没有标题", "", SettingsPage.title(SettingsPage.ROW_COUNT));
    }

    @Test public void phonePadRowIsASwitchInsteadOfAnAction() {
        /* v0.3.0.5：手机手柄从「点开就弹二维码」的动作行改成功能开关行，默认关闭。 */
        assertEquals("手机手柄行不再是动作行", 0, SettingsPage.action(SettingsPage.ROW_PHONE_PAD));
        assertTrue("手机手柄行必须是开关行", SettingsPage.toggle(SettingsPage.ROW_PHONE_PAD));

        /* 右侧文案：关就是「关」，开的时候在开关状态后面带上连接状态。 */
        assertEquals("关", SettingsPage.value(SettingsPage.ROW_PHONE_PAD, "0.3.0.5",
                false, false, true, false, false, "已连接 小米15"));
        assertEquals("关", SettingsPage.value(SettingsPage.ROW_PHONE_PAD, "0.3.0.5",
                false, false, true, false, false, ""));
        assertEquals("开 · 未连接", SettingsPage.value(SettingsPage.ROW_PHONE_PAD, "0.3.0.5",
                false, false, true, false, true, SettingsPage.PHONE_PAD_IDLE));
        assertEquals("开 · 已连接 小米15", SettingsPage.value(SettingsPage.ROW_PHONE_PAD, "0.3.0.5",
                false, false, true, false, true, "已连接 小米15"));

        String activate = methodBody(read(ARCADE_VIEW), "private void activateSettingRow(int row)");
        assertTrue("设置页点击要落到开关切换，而不是直接开浮层",
                activate.contains("SettingsPage.ROW_PHONE_PAD")
                        && activate.contains("setPhonePadService(!phonePadServiceOn)"));
        assertFalse("设置页不再有「打开二维码」这个动作入口", activate.contains("ACTION_OPEN_PHONE_PAD"));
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

    @Test public void phonePadCellDoesNotCollideWithThePadStyleCell() {
        assertNotEquals("手机手柄与按键样式必须是两个格位",
                PauseDialog.CELL_PHONE_PAD, PauseDialog.CELL_PAD_STYLE);
        assertNotEquals(PauseDialog.CELL_PHONE_PAD, PauseDialog.CELL_PAD);
        assertEquals("按键样式顺延到右下角", 8, PauseDialog.CELL_PAD_STYLE);
        assertTrue("按键样式在最右列",
                PauseDialog.centerX(PauseDialog.CELL_PAD_STYLE) > PauseDialog.centerX(PauseDialog.CELL_PHONE_PAD));
        assertEquals(PauseDialog.centerY(PauseDialog.CELL_PHONE_PAD),
                PauseDialog.centerY(PauseDialog.CELL_PAD_STYLE), 0.0001f);

        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.setPad(true, true, true, true);
        /* 两格的中心点必须各自命中自己，不能互相盖住。 */
        assertEquals(PauseDialog.CELL_PHONE_PAD,
                dialog.itemAt(PauseDialog.centerX(PauseDialog.CELL_PHONE_PAD),
                        PauseDialog.centerY(PauseDialog.CELL_PHONE_PAD)));
        assertEquals(PauseDialog.CELL_PAD_STYLE,
                dialog.itemAt(PauseDialog.centerX(PauseDialog.CELL_PAD_STYLE),
                        PauseDialog.centerY(PauseDialog.CELL_PAD_STYLE)));
        assertEquals("按键样式", PauseDialog.layout()[PauseDialog.CELL_PAD_STYLE]);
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
