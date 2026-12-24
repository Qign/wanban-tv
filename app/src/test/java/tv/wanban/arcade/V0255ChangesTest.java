package tv.wanban.arcade;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;
import java.lang.reflect.Field;
import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.service.nes.NesGameModule;

/**
 * v0.2.5.5 unit coverage: 手机摇杆按角度做八向、只认底盘那一小片区域，
 * 以及 NES 的 START / SELECT 拿到"最短按住"保护。
 *
 * <p>0.2.5.4 反馈里最扎手的一条是手机端"按 A 变成拖摇杆"：老实现的 stickKeys 对全屏任意
 * 坐标都做横竖阈值判定，手指按在右侧 A 键上，离心距直接满偏，于是 A 永远按不到。
 *
 * <p>v0.4：坐标不再是静态常量，改为先 {@link VirtualPadInput#updateLayout} 再读布局字段；
 * 并补上横屏真机的几何回归：A/B 间隙、十字键纵向位置、摇杆单一死区。
 *
 * <p>v0.4.2：摇杆收敛为四向（当前只服务 FC），斜向不再输出组合键，全归到最近的正方向。
 */
public class V0255ChangesTest {

    private static final int W = 1280, H = 720;

    private static float f(VirtualPadInput pad, String name) throws Exception {
        Field field = VirtualPadInput.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getFloat(pad);
    }

    private static VirtualPadInput stickPad() {
        VirtualPadInput pad = new VirtualPadInput();
        pad.setMode(VirtualPadInput.MODE_JOYSTICK);
        pad.updateLayout(W, H, 2f, 0, 0, 0, 0);
        return pad;
    }

    private static int[] at(VirtualPadInput pad, float dx, float dy) {
        try {
            return pad.stickKeys(f(pad, "dpadCx") + dx, f(pad, "dpadCy") + dy);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test public void fourSectorsFollowTheFingerAngle() {
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT,
                at(stickPad(), 100, 0)[0]);
        /* v0.4.2：四向 —— 斜向不再出组合键，归到最近的正方向（测试点避开正 45° 分界线，避免浮点抖动）。 */
        assertArrayEquals("右下 46.7 度归到向下",
                new int[]{KeyEvent.KEYCODE_DPAD_DOWN},
                at(stickPad(), 80, 85));
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, at(stickPad(), 0, 100)[0]);
        assertArrayEquals("左下 138.4 度归到向左",
                new int[]{KeyEvent.KEYCODE_DPAD_LEFT},
                at(stickPad(), -90, 80));
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, at(stickPad(), -100, 0)[0]);
        assertArrayEquals("左上 -131.6 度归到向上",
                new int[]{KeyEvent.KEYCODE_DPAD_UP},
                at(stickPad(), -80, -90));
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, at(stickPad(), 0, -100)[0]);
        assertArrayEquals("右上 -41.6 度归到向右",
                new int[]{KeyEvent.KEYCODE_DPAD_RIGHT},
                at(stickPad(), 90, -80));
    }

    @Test public void stickNeverOutputsDiagonals() {
        VirtualPadInput pad = stickPad();
        for (int deg = -180; deg < 180; deg += 5) {
            double rad = Math.toRadians(deg);
            int[] keys = at(pad, (float) (Math.cos(rad) * 100f), (float) (Math.sin(rad) * 100f));
            assertEquals("四向摇杆任何角度都只出一个方向，deg=" + deg, 1, keys.length);
        }
    }

    @Test public void stickHysteresisHoldsTheCurrentDirectionAcrossTheBoundary() {
        /* 当前在"右"扇区时，手指压到 45° 边界附近（50°）还不该被 10° 滞回之外的抖动切走；
           超过 45° + 10° = 55° 才切到"下"。 */
        VirtualPadInput pad = stickPad();
        int[] right = at(pad, 100, 0);
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, right[0]);
        int[] near = at(pad, 64, 77);   /* ≈50.3° */
        assertEquals("滞回区内保持原方向", KeyEvent.KEYCODE_DPAD_RIGHT, near[0]);
        int[] past = at(pad, 55, 82);   /* ≈56.2° */
        assertEquals("超过滞回角才切向下", KeyEvent.KEYCODE_DPAD_DOWN, past[0]);
    }

    @Test public void shallowAnglesStillPickTheNearestCardinal() {
        /* 20 度以内的一点点偏移仍算正右，不能因为手抖就变成斜向。 */
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, at(stickPad(), 110, 20)[0]);
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, at(stickPad(), 15, 110)[0]);
    }

    @Test public void stickOnlyLivesInsideItsBase() throws Exception {
        VirtualPadInput pad = stickPad();
        assertTrue("底盘中心当然算摇杆",
                pad.stickArea(f(pad, "dpadCx"), f(pad, "dpadCy")));
        assertFalse("右侧 A 键绝不能落进摇杆区",
                pad.stickArea(f(pad, "confirmX"), f(pad, "confirmY")));
        assertFalse("START 键也不能",
                pad.stickArea(f(pad, "startX"), f(pad, "startY")));
        assertFalse("SELECT 键也不能",
                pad.stickArea(f(pad, "selectX"), f(pad, "selectY")));
        assertFalse("第二动作键也不能",
                pad.stickArea(f(pad, "secondX"), f(pad, "secondY")));
        VirtualPadInput cross = new VirtualPadInput();
        cross.setMode(VirtualPadInput.MODE_DPAD);
        cross.updateLayout(W, H, 2f, 0, 0, 0, 0);
        assertFalse("十字键模式下没有摇杆区", cross.stickArea(
                f(cross, "dpadCx"), f(cross, "dpadCy")));
    }

    @Test public void deadZoneAndOverreachBehave() {
        VirtualPadInput pad = stickPad();
        assertEquals("死区内不送方向", 0, at(pad, 5, 3).length);
        /* 拖到底盘外仍然只算一个方向，真空距不该被当成两倍推力。 */
        assertEquals(KeyEvent.KEYCODE_DPAD_RIGHT, at(pad, 400, 0)[0]);
    }

    @Test public void stickRespondsRightOutsideTheDeadZone() throws Exception {
        /* v0.4：有效死区只剩 joyDead(16u)。旧实现还有一道 35% 半径（≈69px）的门槛，
           手指在 24~69px 之间杆头在动却不出方向，手感发木。 */
        VirtualPadInput pad = new VirtualPadInput();
        pad.setMode(VirtualPadInput.MODE_JOYSTICK);
        pad.updateLayout(2400, 1080, 2.625f, 0, 0, 0, 0);
        float dead = f(pad, "joyDead");
        assertEquals("24px 内仍是死区", 0, at(pad, dead - 4f, 0).length);
        assertEquals("刚过死区就该出方向", KeyEvent.KEYCODE_DPAD_RIGHT,
                at(pad, dead + 6f, 0)[0]);
    }

    @Test public void actionKeysKeepClearGap() throws Exception {
        /* v0.4：旧公式让 A/B 两圆水平方向正好相切，带手势区时实测间隙 < 1px。 */
        VirtualPadInput pad = new VirtualPadInput();
        pad.updateLayout(2400, 1080, 2.625f, 100, 0, 0, 126);
        float dx = f(pad, "confirmX") - f(pad, "secondX");
        float dy = f(pad, "confirmY") - f(pad, "secondY");
        float gap = (float) Math.hypot(dx, dy) - f(pad, "confirmR") - f(pad, "secondR");
        float unit = 1080f / 720f;
        assertTrue("A/B 间隙至少 SECOND_GAP(16u≈24px)，实测 " + gap, gap >= 16f * unit - 0.5f);
    }

    @Test public void dpadStaysInTheThumbBandOnLandscape() throws Exception {
        /* v0.4：横屏 shortSide==屏高，旧值 0.36 会把十字键顶到屏幕中线附近。 */
        VirtualPadInput pad = new VirtualPadInput();
        pad.updateLayout(2400, 1080, 2.625f, 0, 0, 0, 0);
        float cy = f(pad, "dpadCy");
        float bottom = cy + f(pad, "arm") + f(pad, "keySize") / 2f;
        assertTrue("十字键中心不能高过屏幕纵向 55%", cy > 1080f * 0.55f);
        assertTrue("十字键底边应落在屏幕 80% 以下，实测 " + bottom, bottom >= 1080f * 0.80f);
        assertTrue("十字键底边不能压进底部安全区", bottom <= 1080f - f(pad, "insetBottom"));
    }

    @Test public void startAndSelectGetTheMinimumHold() {
        assertTrue("START 要保护", NesGameModule.isTapKey(NesGameModule.BIT_START));
        assertTrue("SELECT 也要", NesGameModule.isTapKey(NesGameModule.BIT_SELECT));
        assertFalse("A 不能被延迟", NesGameModule.isTapKey(NesGameModule.BIT_A));
        assertFalse("方向键不能被延迟", NesGameModule.isTapKey(NesGameModule.BIT_LEFT));
        assertTrue("最短按住必须够好几帧", NesGameModule.TAP_HOLD_MS >= 100);
    }
}
