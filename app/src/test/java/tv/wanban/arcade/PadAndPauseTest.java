package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesRom;

/**
 * ③ ④ unit coverage: the virtual pad follows each game's own capability
 * declaration, the pause panel is a horizontal three item row with the
 * television overlay switch, and the television overlay only covers the
 * console buttons while the remote arrows keep their meaning.
 */
public class PadAndPauseTest {

    /* ---------------- ③ capability driven virtual pad ---------------- */

    @Test public void nesDeclaresOnlyTheConsoleButtons() {
        /* v0.4.0.3：内置 FC 下线后注册表里不应再有模拟器条目；一旦市场条目改走模拟器，
           这里仍会逐个校验手柄契约，不会变成空跑。 */
        int emulatorEntries = 0;
        for (GameMetadata meta : GameRegistry.get().all()) {
            if (meta.module != NesGameModule.class) continue;
            emulatorEntries++;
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
        assertEquals("内置 FC 下线后不应再有模拟器注册项", 0, emulatorEntries);
        assertEquals(0, NesRom.ALL.length);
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
        GameMetadata noKeys = new GameMetadata("test.pointer", GameMetadata.KIND_WEB, "鼠标示例", "M",
                GameMetadata.DEV_REMOTE | GameMetadata.DEV_MOUSE, GameMetadata.LAYOUT_CENTERED,
                GameMetadata.NEED_CONFIRM, null, null);
        assertTrue(noKeys.pad.empty());
        assertTrue(noKeys.touchOnly());
        assertFalse(noKeys.declares(GameMetadata.PAD_DPAD));

        GameMetadata dpadOnly = new GameMetadata("test.dpad", GameMetadata.KIND_WEB, "只吃方向", "D",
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
        assertEquals("default focus must sit on 继续", PauseDialog.CELL_CONTINUE, dialog.selected());
        assertEquals("继续", dialog.label(PauseDialog.CELL_CONTINUE));
        assertEquals("重新开始", dialog.label(PauseDialog.CELL_RESTART));
        assertEquals("返回大厅·保留", dialog.label(PauseDialog.CELL_SAVE_EXIT));
        assertEquals("返回大厅", dialog.label(PauseDialog.CELL_FRESH_EXIT));
        assertEquals("虚拟按键", dialog.label(PauseDialog.CELL_PAD));
        assertFalse("音效 is a cell, not a gap", dialog.isEmpty(PauseDialog.CELL_SOUND));
        assertTrue("top right corner (slot 2) is a 可扩展 placeholder", dialog.isEmpty(2));
        /* 0.5.2.5 按 DS-05 槽位摆放：左下 6 = 手机手柄，中下 7 = 虚拟按键，右下 8 为占位格。 */
        assertFalse("bottom left is the handheld handset entry",
                dialog.isEmpty(PauseDialog.CELL_PHONE_PAD));
        assertTrue("手机手柄 entry is always clickable",
                dialog.cellEnabled(PauseDialog.CELL_PHONE_PAD));
        assertEquals("手机手柄", dialog.labelOf(PauseDialog.CELL_PHONE_PAD));
        assertFalse("bottom right is empty placeholder", dialog.cellEnabled(8));
        assertTrue("bottom right is empty now", dialog.isEmpty(8));
        assertFalse("音乐控制 is gone from the panel",
                dialog.label(PauseDialog.CELL_RESTART).contains("音乐"));
        dialog.setPad(true, true, true, false);
        assertTrue("电视布局下虚拟按键格不可用（保持原电视口径）", dialog.isEmpty(PauseDialog.CELL_PAD));
        dialog.close();
        assertFalse(dialog.visible());
    }

    @Test public void pausePanelMovesSkipEmptyCellsAndDoNotWrap() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.move(0, -1);
        assertEquals(PauseDialog.CELL_RESTART, dialog.selected());
        dialog.move(1, 0);
        assertEquals("right of 重新开始 is slot 2 placeholder, focus must stay", PauseDialog.CELL_RESTART, dialog.selected());
        dialog.move(0, 1);
        assertEquals(PauseDialog.CELL_CONTINUE, dialog.selected());
        dialog.move(1, 0);
        assertEquals(PauseDialog.CELL_FRESH_EXIT, dialog.selected());
        dialog.move(0, -1);
        assertEquals("up from 返回大厅 crosses slot 2 placeholder and stops at top edge",
                PauseDialog.CELL_FRESH_EXIT, dialog.selected());
        dialog.move(-1, 0);
        assertEquals(PauseDialog.CELL_CONTINUE, dialog.selected());
        dialog.move(-1, 0);
        assertEquals(PauseDialog.CELL_SOUND, dialog.selected());
        dialog.move(0, 1);
        assertEquals(PauseDialog.CELL_PHONE_PAD, dialog.selected());
        dialog.move(0, 1);
        assertEquals("bottom edge does not wrap", PauseDialog.CELL_PHONE_PAD, dialog.selected());
        dialog.move(-1, 0);
        assertEquals("left edge does not wrap to the right edge", PauseDialog.CELL_PHONE_PAD, dialog.selected());
        dialog.move(1, 0);
        assertEquals(PauseDialog.CELL_PAD, dialog.selected());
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
        assertTrue("按键样式已移入 layout 包", dialog.isEmpty(8));

        /* 老的两参接口等价于“显隐开着”，避免历史调用点行为漂移。 */
        dialog.setPad(true, true);
        assertEquals("虚拟按键 开", dialog.labelOf(PauseDialog.CELL_PAD));
        dialog.setPad(true, false);
        assertEquals("虚拟按键 开", dialog.labelOf(PauseDialog.CELL_PAD));
    }

    @Test public void pausePanelHitTestsTheGridCentres() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        assertEquals(PauseDialog.CELL_SAVE_EXIT, dialog.itemAt(PauseDialog.centerX(0), PauseDialog.centerY(0)));
        assertEquals(PauseDialog.CELL_RESTART, dialog.itemAt(PauseDialog.centerX(1), PauseDialog.centerY(1)));
        assertEquals(PauseDialog.CELL_SOUND, dialog.itemAt(PauseDialog.centerX(3), PauseDialog.centerY(3)));
        assertEquals(PauseDialog.CELL_CONTINUE, dialog.itemAt(PauseDialog.centerX(4), PauseDialog.centerY(4)));
        assertEquals(PauseDialog.CELL_FRESH_EXIT, dialog.itemAt(PauseDialog.centerX(5), PauseDialog.centerY(5)));
        assertEquals(PauseDialog.CELL_PHONE_PAD, dialog.itemAt(PauseDialog.centerX(6), PauseDialog.centerY(6)));
        assertEquals(PauseDialog.CELL_PAD, dialog.itemAt(PauseDialog.centerX(7), PauseDialog.centerY(7)));
        assertEquals("slot 2 placeholder hits nothing", -1,
                dialog.itemAt(PauseDialog.centerX(2), PauseDialog.centerY(2)));
        assertEquals("slot 8 placeholder hits nothing", -1,
                dialog.itemAt(PauseDialog.centerX(8), PauseDialog.centerY(8)));
        assertEquals("outside the panel hits nothing", -1, dialog.itemAt(12f, 12f));
    }


}
