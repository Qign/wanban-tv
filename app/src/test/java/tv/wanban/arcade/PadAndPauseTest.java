package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.MotionEvent;

import org.junit.Test;

/**
 * ③ ④ unit coverage: the virtual pad follows each game's own capability
 * declaration, the pause panel is a horizontal three item row with the
 * television overlay switch, and the television overlay only covers the
 * console buttons while the remote arrows keep their meaning.
 */
public class PadAndPauseTest {

    /* ---------------- ③ capability driven virtual pad ---------------- */

    @Test public void nesDeclaresOnlyTheConsoleButtons() {
        for (int id = NesRom.FIRST_ID; id <= NesRom.LAST_ID; id++) {
            GameMetadata meta = GameCatalog.meta(id);
            assertNotNull(meta);
            int expected = GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM
                    | GameMetadata.PAD_SECOND | GameMetadata.PAD_START | GameMetadata.PAD_SELECT;
            assertEquals("NES pad must be exactly dpad + A + B + START + SELECT",
                    expected, meta.pad.buttons);
            assertEquals("A", meta.pad.confirm);
            assertEquals("B", meta.pad.second);
            assertEquals("START", meta.pad.start);
            assertEquals(GameMetadata.SECOND_KEY_B, meta.pad.secondKey);
            assertFalse("NES is never touch-only", meta.touchOnly());
        }
    }

    @Test public void noGameDeclaresAnXOrYKey() {
        int known = GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND
                | GameMetadata.PAD_START | GameMetadata.PAD_SELECT;
        for (GameMetadata meta : GameRegistry.get().all()) {
            assertEquals("undeclared pad bit on " + meta.name, 0, meta.pad.buttons & ~known);
            assertFalse(meta.name + " must not label a key X", "X".equals(meta.pad.confirm)
                    || "X".equals(meta.pad.second) || "X".equals(meta.pad.start));
            assertFalse(meta.name + " must not label a key Y", "Y".equals(meta.pad.confirm)
                    || "Y".equals(meta.pad.second) || "Y".equals(meta.pad.start));
        }
    }

    @Test public void gamesThatDeclareNothingStayPointerOnly() {
        GameMetadata noKeys = new GameMetadata(99, "鼠标示例", "M",
                GameMetadata.DEV_REMOTE | GameMetadata.DEV_MOUSE, GameMetadata.LAYOUT_CENTERED,
                GameMetadata.NEED_CONFIRM, null, null);
        assertTrue(noKeys.pad.empty());
        assertTrue(noKeys.touchOnly());
        assertFalse(noKeys.declares(GameMetadata.PAD_DPAD));

        GameMetadata dpadOnly = new GameMetadata(98, "只吃方向", "D",
                GameMetadata.DEV_REMOTE, GameMetadata.LAYOUT_CENTERED,
                GameMetadata.NEED_DPAD, null, GameMetadata.pad(GameMetadata.PAD_DPAD, ""));
        assertFalse(dpadOnly.touchOnly());
        assertTrue(dpadOnly.declares(GameMetadata.PAD_DPAD));
        assertFalse(dpadOnly.declares(GameMetadata.PAD_CONFIRM));
        assertEquals("", dpadOnly.pad.confirm);
    }

    @Test public void nesKeyMapStillHasNoXOrY() {
        assertEquals(NesGameModule.BIT_A, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(NesGameModule.BIT_B, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_B, true));
        assertEquals(NesGameModule.BIT_START, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_START, true));
        assertEquals(NesGameModule.BIT_SELECT, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_SELECT, true));
        assertEquals(NesGameModule.KEY_CANCEL, NesGameModule.bit(KeyEvent.KEYCODE_BACK, true));
        assertEquals(NesGameModule.BIT_LEFT, NesGameModule.bit(KeyEvent.KEYCODE_DPAD_LEFT, true));
        assertEquals("controller X is not a declared console key",
                NesGameModule.KEY_NONE, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_X, true));
        assertEquals("controller Y is not a declared console key",
                NesGameModule.KEY_NONE, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_Y, true));
    }

    /* ---------------- ① nine cell pause panel ---------------- */

    @Test public void pausePanelIsANineCellGrid() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        assertTrue(dialog.visible());
        assertEquals("default focus must sit on 继续游戏", PauseDialog.CELL_CONTINUE, dialog.selected());
        assertEquals("继续游戏", dialog.label(PauseDialog.CELL_CONTINUE));
        assertEquals("重新开始", dialog.label(PauseDialog.CELL_RESTART));
        assertEquals("返回大厅·保留", dialog.label(PauseDialog.CELL_SAVE_EXIT));
        assertEquals("返回大厅·重新", dialog.label(PauseDialog.CELL_FRESH_EXIT));
        assertEquals("虚拟按键", dialog.label(PauseDialog.CELL_PAD));
        assertFalse("音效 is a cell, not a gap", dialog.isEmpty(PauseDialog.CELL_SOUND));
        assertTrue("top right corner is empty", dialog.isEmpty(2));
        /* v0.2.5.2: 左下角不再是空格，改成手机虚拟按键的样式开关。 */
        assertTrue("bottom left is the pad style switch now",
                dialog.cellEnabled(PauseDialog.CELL_PAD_STYLE));
        assertEquals("按键样式 方向键", dialog.labelOf(PauseDialog.CELL_PAD_STYLE));
        assertTrue("bottom right corner is empty", dialog.isEmpty(8));
        assertFalse("音乐控制 is gone from the panel",
                dialog.label(PauseDialog.CELL_RESTART).contains("音乐"));
        dialog.close();
        assertFalse(dialog.visible());
    }

    @Test public void pausePanelMovesSkipEmptyCellsAndDoNotWrap() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.move(0, -1);
        assertEquals(PauseDialog.CELL_RESTART, dialog.selected());
        dialog.move(1, 0);
        assertEquals("right of 重新开始 is a gap, focus must stay", PauseDialog.CELL_RESTART, dialog.selected());
        dialog.move(0, 1);
        assertEquals(PauseDialog.CELL_CONTINUE, dialog.selected());
        dialog.move(0, 1);
        assertEquals(PauseDialog.CELL_PAD, dialog.selected());
        dialog.move(1, 0);
        assertEquals("right of 虚拟按键 is a gap, focus must stay", PauseDialog.CELL_PAD, dialog.selected());
        dialog.move(-1, 0);
        assertEquals("left of 虚拟按键 is the pad style switch in 0.2.5.2",
                PauseDialog.CELL_PAD_STYLE, dialog.selected());
        dialog.move(0, -1);
        assertEquals(PauseDialog.CELL_SAVE_EXIT, dialog.selected());
        dialog.move(-1, 0);
        assertEquals("left edge does not wrap to the right edge",
                PauseDialog.CELL_SAVE_EXIT, dialog.selected());
        dialog.move(0, -1);
        assertEquals(PauseDialog.CELL_SOUND, dialog.selected());
        dialog.move(-1, 0);
        assertEquals("音效 is already the top left corner", PauseDialog.CELL_SOUND, dialog.selected());
    }

    @Test public void pausePanelActivateReturnsTheMatchingResult() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.select(PauseDialog.CELL_CONTINUE);
        assertEquals(PauseDialog.RESULT_CONTINUE, dialog.activate());
        dialog.select(PauseDialog.CELL_RESTART);
        assertEquals(PauseDialog.RESULT_RESTART, dialog.activate());
        dialog.select(PauseDialog.CELL_SAVE_EXIT);
        assertEquals(PauseDialog.RESULT_EXIT_KEEP, dialog.activate());
        dialog.select(PauseDialog.CELL_FRESH_EXIT);
        assertEquals(PauseDialog.RESULT_EXIT_FRESH, dialog.activate());
        dialog.select(PauseDialog.CELL_SOUND);
        assertEquals(PauseDialog.RESULT_TOGGLE_SOUND, dialog.activate());
        dialog.select(PauseDialog.CELL_PAD);
        assertEquals(PauseDialog.RESULT_TOGGLE_PAD, dialog.activate());
        dialog.select(PauseDialog.CELL_PAD_STYLE);
        assertEquals(PauseDialog.RESULT_TOGGLE_PAD_STYLE, dialog.activate());
    }

    @Test public void pausePanelCarriesOneSoundSwitchAndThePadSwitch() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.setSound(true);
        assertEquals("音效 开", dialog.labelOf(PauseDialog.CELL_SOUND));
        dialog.setSound(false);
        assertEquals("音效 关", dialog.labelOf(PauseDialog.CELL_SOUND));

        /* v0.2.5.2: 一个开关同时管电视浮层和手机虚拟键，这一格只显示开/关。 */
        dialog.setPad(false, false, false);
        assertEquals("虚拟按键 关", dialog.labelOf(PauseDialog.CELL_PAD));
        dialog.setPad(true, false, true);
        assertEquals("虚拟按键 开", dialog.labelOf(PauseDialog.CELL_PAD));
        dialog.setPad(true, true, true);
        assertEquals("样式不再混进显隐文案", "虚拟按键 开", dialog.labelOf(PauseDialog.CELL_PAD));
        assertEquals("按键样式 摇杆", dialog.labelOf(PauseDialog.CELL_PAD_STYLE));

        /* 老的两参接口等价于“显隐开着”，避免历史调用点行为漂移。 */
        dialog.setPad(true, true);
        assertEquals("虚拟按键 开", dialog.labelOf(PauseDialog.CELL_PAD));
        assertEquals("按键样式 摇杆", dialog.labelOf(PauseDialog.CELL_PAD_STYLE));
        dialog.setPad(true, false);
        assertEquals("按键样式 方向键", dialog.labelOf(PauseDialog.CELL_PAD_STYLE));
    }

    @Test public void pausePanelHitTestsTheGridCentres() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        assertEquals(PauseDialog.CELL_SOUND, dialog.itemAt(430f, 270f));
        assertEquals(PauseDialog.CELL_RESTART, dialog.itemAt(640f, 270f));
        assertEquals(PauseDialog.CELL_SAVE_EXIT, dialog.itemAt(430f, 406f));
        assertEquals(PauseDialog.CELL_CONTINUE, dialog.itemAt(640f, 406f));
        assertEquals(PauseDialog.CELL_FRESH_EXIT, dialog.itemAt(850f, 406f));
        assertEquals(PauseDialog.CELL_PAD, dialog.itemAt(640f, 542f));
        assertEquals(PauseDialog.CELL_PAD_STYLE, dialog.itemAt(430f, 542f));
        assertEquals("outside the panel hits nothing", -1, dialog.itemAt(12f, 12f));
    }


    /* ---------------- ④ television three-chip overlay (v0.2.5.4) ---------------- */

    private static final class Recorder implements TvGamepadOverlay.Sink {
        int key = -1;
        boolean down;
        int calls;
        int offs;

        @Override public void onPadKey(int keyCode, boolean isDown) {
            key = keyCode;
            down = isDown;
            calls++;
        }

        @Override public void onPadOff() { offs++; }
    }

    /* 三颗 chip 在 1280x720 设计坐标里的中心点，对应 TvGamepadOverlay 的布局常量。 */
    private static final float CHIP_Y = 652f;
    private static final float OK_X = 452f;
    private static final float START_X = 640f;
    private static final float OFF_X = 828f;

    @Test public void overlayOnlyCarriesSelectStartAndOff() {
        assertEquals(3, TvGamepadOverlay.CHIP_COUNT);
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, TvGamepadOverlay.chipKey(TvGamepadOverlay.CHIP_OK));
        assertEquals(KeyEvent.KEYCODE_BUTTON_START,
                TvGamepadOverlay.chipKey(TvGamepadOverlay.CHIP_START));
        assertEquals("关闭键不注入任何手柄键", KeyEvent.KEYCODE_UNKNOWN,
                TvGamepadOverlay.chipKey(TvGamepadOverlay.CHIP_OFF));
        assertEquals("选择键", TvGamepadOverlay.chipLabel(TvGamepadOverlay.CHIP_OK));
        assertEquals("开始键", TvGamepadOverlay.chipLabel(TvGamepadOverlay.CHIP_START));
        assertEquals("关闭", TvGamepadOverlay.chipLabel(TvGamepadOverlay.CHIP_OFF));
        assertEquals("默认焦点落在开始键上 —— 进模拟器第一件事通常是按开始",
                TvGamepadOverlay.CHIP_START, new TvGamepadOverlay().focus());
    }

    @Test public void overlayTapInjectsTheSelectKey() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        assertTrue(pad.handleTouch(OK_X, CHIP_Y, MotionEvent.ACTION_DOWN, sink));
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, sink.key);
        assertTrue(sink.down);
        assertEquals(TvGamepadOverlay.CHIP_OK, pad.pressed());
        assertTrue(pad.handleTouch(OK_X, CHIP_Y, MotionEvent.ACTION_UP, sink));
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, sink.key);
        assertFalse(sink.down);
        assertEquals(-1, pad.pressed());
        assertEquals("一次点按正好一按一放", 2, sink.calls);
    }

    @Test public void overlayTapInjectsTheStartKey() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        assertTrue(pad.handleTouch(START_X, CHIP_Y, MotionEvent.ACTION_DOWN, sink));
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, sink.key);
        assertTrue(sink.down);
        assertTrue(pad.handleTouch(START_X, CHIP_Y, MotionEvent.ACTION_UP, sink));
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, sink.key);
        assertFalse(sink.down);
        assertEquals(2, sink.calls);
    }

    @Test public void overlayOffChipAsksTheViewToHideThePad() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        assertTrue(pad.handleTouch(OFF_X, CHIP_Y, MotionEvent.ACTION_DOWN, sink));
        assertEquals("关闭键不注入手柄键", 0, sink.calls);
        assertEquals(0, sink.offs);
        assertTrue(pad.handleTouch(OFF_X, CHIP_Y, MotionEvent.ACTION_UP, sink));
        assertEquals("抬手这一下才真正关掉并落盘", 1, sink.offs);
        assertEquals(0, sink.calls);
    }

    @Test public void overlayIgnoresTapsOutsideTheRow() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        assertFalse(pad.handleTouch(10f, 10f, MotionEvent.ACTION_DOWN, sink));
        assertFalse(pad.handleTouch(10f, 10f, MotionEvent.ACTION_UP, sink));
        assertEquals(0, sink.calls);
        assertEquals(0, sink.offs);
    }

    @Test public void overlayTakesRemoteKeysThroughExplicitEntries() {
        /* v0.2.5.6（1219 反馈 3）：遥控器方向键与确认键改由浮层处理，入口是两个显式方法
           moveFocus / confirm；浮层自己不注册 View 的 onKeyDown/onKeyUp —— 什么时候把键
           转给浮层，由 ArcadeView 一处决定。 */
        assertTrue("方向键挪焦点入口", hasMethod("moveFocus"));
        assertTrue("确认键入口", hasMethod("confirm"));
        assertFalse("浮层不自己接管按键分发", hasMethod("onKeyDown"));
        assertFalse("浮层不自己接管按键分发", hasMethod("onKeyUp"));
    }

    private static boolean hasMethod(String name) {
        for (java.lang.reflect.Method m : TvGamepadOverlay.class.getDeclaredMethods()) {
            if (m.getName().equals(name)) return true;
        }
        return false;
    }

    @Test public void overlayReleasesAHeldChipWhenTheGamePauses() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        pad.handleTouch(START_X, CHIP_Y, MotionEvent.ACTION_DOWN, sink);
        assertEquals(TvGamepadOverlay.CHIP_START, pad.pressed());
        pad.releaseAll(sink);
        assertFalse(sink.down);
        assertEquals(-1, pad.pressed());
        int calls = sink.calls;
        pad.releaseAll(sink);
        assertEquals("second release is a no-op", calls, sink.calls);
    }
}
