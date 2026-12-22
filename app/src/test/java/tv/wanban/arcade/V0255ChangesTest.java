package tv.wanban.arcade;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;
import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.service.nes.NesGameModule;

/**
 * v0.2.5.5 unit coverage: 手机摇杆按角度做八向、只认底盘那一小片区域，
 * 以及 NES 的 START / SELECT 拿到"最短按住"保护。
 *
 * <p>0.2.5.4 反馈里最扎手的一条是手机端"按 A 变成拖摇杆"：老实现的 stickKeys 对全屏任意
 * 坐标都做横竖阈值判定，手指按在右侧 A 键上，离心距直接满偏，于是 A 永远按不到。
 */
public class V0255ChangesTest {

    private static VirtualPadInput stickPad() {
        VirtualPadInput pad = new VirtualPadInput();
        pad.setMode(VirtualPadInput.MODE_JOYSTICK);
        return pad;
    }

    private static int[] at(VirtualPadInput pad, float dx, float dy) {
        return pad.stickKeys(VirtualPadInput.DPAD_CX + dx, VirtualPadInput.DPAD_CY + dy);
    }

    @Test public void eightSectorsFollowTheFingerAngle() {
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT,
                at(stickPad(), 100, 0)[0]);
        assertArrayEquals("正右下 45 度是斜向",
                new int[]{KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT},
                at(stickPad(), 80, 80));
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, at(stickPad(), 0, 100)[0]);
        assertArrayEquals(new int[]{KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT},
                at(stickPad(), -80, 80));
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, at(stickPad(), -100, 0)[0]);
        assertArrayEquals(new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT},
                at(stickPad(), -80, -80));
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, at(stickPad(), 0, -100)[0]);
        assertArrayEquals(new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT},
                at(stickPad(), 80, -80));
    }

    @Test public void shallowAnglesStillPickTheNearestCardinal() {
        /* 20 度以内的一点点偏移仍算正右，不能因为手抖就变成斜向。 */
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, at(stickPad(), 110, 20)[0]);
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, at(stickPad(), 15, 110)[0]);
    }

    @Test public void stickOnlyLivesInsideItsBase() {
        VirtualPadInput pad = stickPad();
        assertTrue("底盘中心当然算摇杆", pad.stickArea(VirtualPadInput.DPAD_CX, VirtualPadInput.DPAD_CY));
        assertFalse("右侧 A 键绝不能落进摇杆区",
                pad.stickArea(VirtualPadInput.CONFIRM_X, VirtualPadInput.CONFIRM_Y));
        assertFalse("START 键也不能",
                pad.stickArea(VirtualPadInput.START_X, VirtualPadInput.START_Y));
        assertFalse("SELECT 键也不能",
                pad.stickArea(VirtualPadInput.SELECT_X, VirtualPadInput.SELECT_Y));
        assertFalse("第二动作键也不能",
                pad.stickArea(VirtualPadInput.SECOND_X, VirtualPadInput.SECOND_Y));
        VirtualPadInput cross = new VirtualPadInput();
        cross.setMode(VirtualPadInput.MODE_DPAD);
        assertFalse("十字键模式下没有摇杆区", cross.stickArea(
                VirtualPadInput.DPAD_CX, VirtualPadInput.DPAD_CY));
    }

    @Test public void deadZoneAndOverreachBehave() {
        VirtualPadInput pad = stickPad();
        assertEquals("死区内不送方向", 0, at(pad, 5, 3).length);
        /* 拖到底盘外仍然只算一个方向，真空距不该被当成两倍推力。 */
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, at(pad, 400, 0)[0]);
    }

    @Test public void startAndSelectGetTheMinimumHold() {
        assertTrue("START 要保护", NesGameModule.isTapKey(NesGameModule.BIT_START));
        assertTrue("SELECT 也要", NesGameModule.isTapKey(NesGameModule.BIT_SELECT));
        assertFalse("A 不能被延迟", NesGameModule.isTapKey(NesGameModule.BIT_A));
        assertFalse("方向键不能被延迟", NesGameModule.isTapKey(NesGameModule.BIT_LEFT));
        assertTrue("最短按住必须够好几帧", NesGameModule.TAP_HOLD_MS >= 100);
    }
}
