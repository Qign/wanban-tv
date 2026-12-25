package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;
import tv.wanban.core.hall.HallExitPrompt;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.core.input.TvPadPolicy;
import tv.wanban.service.nes.NesGameModule;

/**
 * v0.2.3 五项改动的单元覆盖：
 * ① 暂停面板文字居中改为相对传入坐标（{@link PauseDialog#centeredX}）；
 * ② 遥控器菜单键别名映射到 START，且不改 START 短按/长按语义；
 * ③ NES 的 B 连发恢复；
 * ④ 电视虚拟手柄浮层三态策略 + 手柄存在性判定；
 * ⑤ 大厅返回键「取消 / 退出」确认框，默认焦点在退出。
 */
public class V023ChangesTest {

    /* ---------------- ① 文字居中 ---------------- */

    @Test public void centeredTextFollowsThePassedCenter() {
        /* 三列按钮：中心点 462 / 640 / 818，各列文字必须落在自己的列上，不能再挤到屏幕正中。 */
        float firstButtonCenter = 380 + 164 / 2f;
        float thirdButtonCenter = 380 + 2 * (164 + 16) + 164 / 2f;
        float measured = 48f;

        assertEquals(firstButtonCenter - measured / 2f,
                PauseDialog.centeredX(firstButtonCenter, measured), 0.01f);
        assertEquals(640f - measured / 2f, PauseDialog.centeredX(640f, measured), 0.01f);
        assertEquals(thirdButtonCenter - measured / 2f,
                PauseDialog.centeredX(thirdButtonCenter, measured), 0.01f);

        assertTrue("第一列文字必须在屏幕左侧",
                PauseDialog.centeredX(firstButtonCenter, measured) < 640f - measured / 2f);
        assertTrue("第三列文字必须在屏幕右侧",
                PauseDialog.centeredX(thirdButtonCenter, measured) > 640f - measured / 2f);
        assertEquals("屏幕居中由调用方传 640 得到", 0f,
                PauseDialog.centeredX(640f, 1280f), 0.01f);
    }

    /* ---------------- ② 菜单键别名 ---------------- */

    @Test public void menuKeyAliasesMapToStart() {
        assertEquals(NesGameModule.BIT_START, NesGameModule.bit(KeyEvent.KEYCODE_MENU, true));
        assertEquals(NesGameModule.BIT_START, NesGameModule.bit(KeyEvent.KEYCODE_SETTINGS, true));
        assertEquals(NesGameModule.BIT_START,
                NesGameModule.bit(KeyEvent.KEYCODE_TV_CONTENTS_MENU, true));
        assertEquals("手柄 START 保持原样",
                NesGameModule.BIT_START, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_START, true));
        assertEquals("SELECT 不被菜单别名污染",
                NesGameModule.BIT_SELECT, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_SELECT, true));
    }

    @Test public void menuAliasesDoNotTouchOtherConsoleKeys() {
        assertEquals(NesGameModule.BIT_A, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(NesGameModule.BIT_B, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_B, true));
        assertEquals(NesGameModule.KEY_CANCEL, NesGameModule.bit(KeyEvent.KEYCODE_BACK, true));
        assertEquals("未声明的按键仍不映射",
                NesGameModule.KEY_NONE, NesGameModule.bit(KeyEvent.KEYCODE_BUTTON_X, true));
    }

    /* ---------------- ③ B 连发 ---------------- */

    @Test public void bAutofireTogglesWhileHeld() {
        int held = NesGameModule.BIT_B | NesGameModule.BIT_A;
        int cycle = NesGameModule.AUTOFIRE_HOLD_FRAMES + NesGameModule.AUTOFIRE_GAP_FRAMES;

        for (int frame = 0; frame < cycle * 3; frame++) {
            int mask = NesGameModule.autofireMask(held, frame, NesGameModule.BIT_B);
            boolean pressed = (mask & NesGameModule.BIT_B) != 0;
            assertEquals("frame " + frame + " B 节奏错位",
                    frame % cycle < NesGameModule.AUTOFIRE_HOLD_FRAMES, pressed);
            assertTrue("连发不得影响 A", (mask & NesGameModule.BIT_A) != 0);
        }
    }

    @Test public void bAutofireLeavesOtherKeysAndReleasedBAlone() {
        int aOnly = NesGameModule.BIT_A;
        for (int frame = 0; frame < 16; frame++) {
            assertEquals("没按 B 时必须原样透传",
                    aOnly, NesGameModule.autofireMask(aOnly, frame, NesGameModule.BIT_B));
            assertEquals("未声明核心连发键时原样透传",
                    NesGameModule.BIT_A | NesGameModule.BIT_B,
                    NesGameModule.autofireMask(NesGameModule.BIT_A | NesGameModule.BIT_B, frame, 0));
        }
        assertEquals("B 熄灭段仍然是有效的按键掩码",
                NesGameModule.BIT_A, NesGameModule.autofireMask(NesGameModule.BIT_A
                        | NesGameModule.BIT_B, NesGameModule.AUTOFIRE_HOLD_FRAMES, NesGameModule.BIT_B));
    }

    /* ---------------- ④ 浮层三态 + 手柄判定 ---------------- */

    @Test public void tvPadPolicyCyclesThroughThreeStates() {
        assertEquals(TvPadPolicy.MODE_AUTO, TvPadPolicy.normalize(7));
        assertEquals(TvPadPolicy.MODE_ON, TvPadPolicy.next(TvPadPolicy.MODE_AUTO));
        assertEquals(TvPadPolicy.MODE_OFF, TvPadPolicy.next(TvPadPolicy.MODE_ON));
        assertEquals(TvPadPolicy.MODE_AUTO, TvPadPolicy.next(TvPadPolicy.MODE_OFF));
        assertEquals("自动", TvPadPolicy.label(TvPadPolicy.MODE_AUTO));
        assertEquals("强制开", TvPadPolicy.label(TvPadPolicy.MODE_ON));
        assertEquals("强制关", TvPadPolicy.label(TvPadPolicy.MODE_OFF));
    }

    @Test public void autoFollowsGamepadPresenceAndManualWins() {
        assertTrue("没手柄时自动显示浮层",
                TvPadPolicy.shouldShow(TvPadPolicy.MODE_AUTO, false));
        assertFalse("有手柄时自动隐藏浮层",
                TvPadPolicy.shouldShow(TvPadPolicy.MODE_AUTO, true));
        assertTrue("强制开压过手柄存在",
                TvPadPolicy.shouldShow(TvPadPolicy.MODE_ON, true));
        assertFalse("强制关压过没有手柄",
                TvPadPolicy.shouldShow(TvPadPolicy.MODE_OFF, false));
    }

    @Test public void storedModeWinsOverLegacyBoolean() {
        assertEquals(TvPadPolicy.MODE_AUTO,
                TvPadPolicy.initialMode(TvPadPolicy.UNKNOWN, false, true));
        assertEquals("旧 tv_pad_on=true 迁移成强制开",
                TvPadPolicy.MODE_ON, TvPadPolicy.initialMode(TvPadPolicy.UNKNOWN, true, true));
        assertEquals("旧 tv_pad_on=false 迁移成强制关",
                TvPadPolicy.MODE_OFF, TvPadPolicy.initialMode(TvPadPolicy.UNKNOWN, true, false));
        assertEquals("新键优先",
                TvPadPolicy.MODE_AUTO,
                TvPadPolicy.initialMode(TvPadPolicy.MODE_AUTO, true, false));
    }

    @Test public void physicalGamepadDetectionIgnoresVirtualAndKeyboard() {
        TvPadPolicy.DeviceInfo keyboard = new TvPadPolicy.DeviceInfo(false, false);
        TvPadPolicy.DeviceInfo gamepad = new TvPadPolicy.DeviceInfo(true, false);
        TvPadPolicy.DeviceInfo virtualPad = new TvPadPolicy.DeviceInfo(true, true);

        assertFalse("只有键盘不算手柄",
                TvPadPolicy.hasPhysicalGamepad(new int[]{1}, id -> keyboard));
        assertFalse("虚拟按键设备不算真手柄",
                TvPadPolicy.hasPhysicalGamepad(new int[]{2}, id -> virtualPad));
        assertTrue("真手柄必须被识别",
                TvPadPolicy.hasPhysicalGamepad(new int[]{1, 3}, id -> id == 3 ? gamepad : keyboard));
        assertFalse("没有设备时不能误判",
                TvPadPolicy.hasPhysicalGamepad(new int[0], id -> gamepad));
        assertFalse(TvPadPolicy.hasPhysicalGamepad(null, id -> gamepad));
    }

    /* ---------------- ⑤ 大厅退出确认 ---------------- */

    @Test public void hallBackOpensPromptFocusedOnExit() {
        HallExitPrompt prompt = new HallExitPrompt();
        assertFalse(prompt.isVisible());
        prompt.open();
        assertTrue(prompt.isVisible());
        assertEquals(2, prompt.items());
        assertEquals("取消", prompt.label(HallExitPrompt.ITEM_CANCEL));
        assertEquals("退出", prompt.label(HallExitPrompt.ITEM_EXIT));
        assertEquals("默认焦点必须落在退出", HallExitPrompt.ITEM_EXIT, prompt.selected());
        assertEquals(HallExitPrompt.RESULT_EXIT, prompt.activate());
    }

    @Test public void hallPromptMovesBetweenTwoItemsAndCancelDoesNothing() {
        HallExitPrompt prompt = new HallExitPrompt();
        prompt.open();
        assertTrue(prompt.move(KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(HallExitPrompt.ITEM_CANCEL, prompt.selected());
        assertEquals(HallExitPrompt.RESULT_CANCEL, prompt.activate());
        assertTrue(prompt.move(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(HallExitPrompt.ITEM_EXIT, prompt.selected());
        assertFalse("OK 键不参与换项", prompt.move(KeyEvent.KEYCODE_DPAD_CENTER));

        prompt.select(0);
        assertEquals(HallExitPrompt.ITEM_CANCEL, prompt.selected());
        prompt.select(9);
        assertEquals("越界选择被忽略", HallExitPrompt.ITEM_CANCEL, prompt.selected());
        prompt.close();
        assertFalse(prompt.isVisible());
    }

    @Test public void hallPromptHitTestsBothButtons() {
        HallExitPrompt prompt = new HallExitPrompt();
        prompt.open();
        assertEquals(HallExitPrompt.ITEM_CANCEL, prompt.itemAt(560, 390));
        assertEquals(HallExitPrompt.ITEM_EXIT, prompt.itemAt(720, 390));
        assertEquals(-1, prompt.itemAt(640, 100));
    }
}
