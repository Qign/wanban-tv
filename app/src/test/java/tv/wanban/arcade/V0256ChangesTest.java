package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/**
 * v0.2.5.6（2023-12-19 反馈 3）：电视三键浮层接管遥控器方向键与确认键。
 * 方向键挪焦点（循环）、确认键注入当前格；选中「关闭」按确认即通知 View 收起浮层，
 * 收起后遥控器恢复直连游戏。
 */
public class V0256ChangesTest {

    private static final class Recorder implements TvGamepadOverlay.Sink {
        int calls;
        int offs;
        int lastKey = Integer.MIN_VALUE;
        boolean lastDown;
        boolean held;

        @Override public void onPadKey(int keyCode, boolean down) {
            calls++;
            lastKey = keyCode;
            lastDown = down;
            held = down;
        }

        @Override public void onPadOff() { offs++; }
    }

    @Test public void remoteFocusStartsOnStartAndCyclesBothWays() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        assertEquals(TvGamepadOverlay.CHIP_START, pad.focus());

        pad.moveFocus(-1, sink);
        assertEquals(TvGamepadOverlay.CHIP_OK, pad.focus());
        pad.moveFocus(-1, sink);
        assertEquals("到头要绕回关闭，不能卡在第一格", TvGamepadOverlay.CHIP_OFF, pad.focus());
        pad.moveFocus(1, sink);
        assertEquals(TvGamepadOverlay.CHIP_OK, pad.focus());
        assertEquals("挪焦点本身不注入手柄键", 0, sink.calls);
    }

    @Test public void remoteConfirmOnSelectChipInjectsThePadAKey() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        pad.moveFocus(-1, sink);
        pad.confirm(true, sink);
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, sink.lastKey);
        assertTrue("按下要注入 down", sink.lastDown);
        assertEquals(TvGamepadOverlay.CHIP_OK, pad.pressed());

        pad.confirm(false, sink);
        assertFalse("抬手要配对释放", sink.held);
        assertEquals(-1, pad.pressed());
    }

    @Test public void remoteConfirmOnStartChipInjectsTheStartKey() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        pad.confirm(true, sink);
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, sink.lastKey);
        assertTrue(sink.lastDown);
        pad.confirm(false, sink);
        assertFalse(sink.held);
    }

    @Test public void remoteConfirmOnOffChipAsksTheViewToHideThePad() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        pad.moveFocus(1, sink);
        assertEquals(TvGamepadOverlay.CHIP_OFF, pad.focus());
        pad.confirm(true, sink);
        assertEquals("关闭不注入手柄键，直接收起浮层", 1, sink.offs);
        assertEquals(0, sink.calls);
    }

    @Test public void remoteFocusMoveReleasesTheChipStillHeld() {
        TvGamepadOverlay pad = new TvGamepadOverlay();
        Recorder sink = new Recorder();
        pad.confirm(true, sink);
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, sink.lastKey);
        assertTrue(sink.held);

        pad.moveFocus(1, sink);
        assertFalse("挪焦点前必须先把手里的键放开", sink.held);
        assertEquals(-1, pad.pressed());
        assertEquals(TvGamepadOverlay.CHIP_OFF, pad.focus());
    }
}
