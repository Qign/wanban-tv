package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;
import tv.wanban.service.nes.NesGameModule;

/**
 * v0.2.5.7（修法B）：手柄输入回到 Android 标准映射。
 *
 * <p>摇杆方向改成"电平"语义——每帧采样一次当前轴值，推住就一直走，回中才松；
 * 原来 {@code stick()/holdAxes()/expireStick()} 那套 260ms 续命与过期清位的自定义逻辑整体下掉，
 * 所以"长按方向键只动一下"不可能再发生。唯一额外保留的只有真手柄 START 长按弹暂停面板。
 */
public class V0257ChangesTest {

    private static final int DIRECTIONS = NesGameModule.BIT_UP | NesGameModule.BIT_DOWN
            | NesGameModule.BIT_LEFT | NesGameModule.BIT_RIGHT;

    @Test public void restingStickReportsNoDirection() {
        assertEquals("回中必须是 0，不能残留方向", 0, NesGameModule.axesBits(0f, 0f));
        assertEquals("死区内不产生方向", 0, NesGameModule.axesBits(0.1f, -0.1f));
    }

    @Test public void eachAxisMapsToItsOwnDirection() {
        assertEquals(NesGameModule.BIT_RIGHT, NesGameModule.axesBits(0.8f, 0f));
        assertEquals(NesGameModule.BIT_LEFT, NesGameModule.axesBits(-0.8f, 0f));
        assertEquals(NesGameModule.BIT_DOWN, NesGameModule.axesBits(0f, 0.8f));
        assertEquals(NesGameModule.BIT_UP, NesGameModule.axesBits(0f, -0.8f));
    }

    @Test public void diagonalPushDrivesTwoDirectionsAtOnce() {
        int bits = NesGameModule.axesBits(-0.7f, -0.6f);
        assertEquals("斜推要同时给左和上，不能只剩一个方向",
                NesGameModule.BIT_LEFT | NesGameModule.BIT_UP, bits);
    }

    @Test public void deadZoneEdgeIsExclusive() {
        assertEquals("正好等于死区不算方向", 0, NesGameModule.axesBits(NesGameModule.AXIS_DEAD, 0f));
        assertEquals(NesGameModule.BIT_RIGHT,
                NesGameModule.axesBits(NesGameModule.AXIS_DEAD + 0.01f, 0f));
        assertTrue("死区要和手柄摇杆口径一致，不能是 0", NesGameModule.AXIS_DEAD > 0f);
    }

    @Test public void axisBitsNeverCoverUpPadButtons() {
        assertEquals(NesGameModule.BIT_A | NesGameModule.BIT_UP,
                NesGameModule.combine(NesGameModule.BIT_A, NesGameModule.BIT_UP));
    }

    @Test public void releasingTheStickKeepsKeysStillHeld() {
        assertEquals("摇杆回中不能连带清掉还按着的方向键",
                NesGameModule.BIT_RIGHT, NesGameModule.combine(NesGameModule.BIT_RIGHT, 0));
        assertEquals("摇杆与按键同向时不重复也不互相清",
                NesGameModule.BIT_RIGHT,
                NesGameModule.combine(NesGameModule.BIT_RIGHT, NesGameModule.BIT_RIGHT));
    }

    @Test public void padKeysGoStraightThroughTheStandardMapping() {
        assertEquals(NesGameModule.BIT_LEFT, NesGameModule.bit(KeyEvent.KEYCODE_DPAD_LEFT, true));
        assertEquals(NesGameModule.BIT_UP, NesGameModule.bit(KeyEvent.KEYCODE_DPAD_UP, true));
        assertEquals(NesGameModule.BIT_A, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(NesGameModule.BIT_B, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_B, true));
        assertEquals(NesGameModule.BIT_START, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_START, true));
    }

    @Test public void axesOnlyEverTouchDirections() {
        assertEquals("右下斜推只给右和下两位", NesGameModule.BIT_RIGHT | NesGameModule.BIT_DOWN,
                NesGameModule.axesBits(1f, 1f));
        assertEquals(0, NesGameModule.axesBits(1f, 1f) & ~DIRECTIONS);
        assertEquals("按键位不被动到", NesGameModule.BIT_A | NesGameModule.BIT_START,
                NesGameModule.combine(NesGameModule.BIT_A | NesGameModule.BIT_START,
                        NesGameModule.axesBits(0f, 0f)));
    }
}
