package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.input.FocusModel;
import tv.wanban.core.input.InputRouter;
import tv.wanban.core.input.Keymap;
import tv.wanban.core.hall.GameCardMenu;
import tv.wanban.core.hall.GameCardMenuFocus;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputEvent;
import tv.wanban.sdk.InputSpec;

/**
 * 交互协议步骤 0/1 的表驱动回归锁：
 * 1) 4.1 动作词表冻结为独立字符串 token；
 * 2) 4.2 默认设备表把六种来源归一成同一语义动作；
 * 3) 旧 ArcadeInput.map/repeats 的按 id 特例迁入 InputSpec 后与现状逐项一致；
 * 4) 4.3 input 字段与 4.4 遥控器可玩自动派生；
 * 5) 5.1/5.2 InputRouter + FocusModel 五个界面动词。
 */
public class InputProtocolTest {

    /* ---------------- 4.1 语义动作词表 ---------------- */

    @Test public void actionVocabularyIsFrozenAsStringTokens() {
        assertEquals("move.up", InputActions.MOVE_UP);
        assertEquals("move.down", InputActions.MOVE_DOWN);
        assertEquals("move.left", InputActions.MOVE_LEFT);
        assertEquals("move.right", InputActions.MOVE_RIGHT);
        assertEquals("confirm", InputActions.CONFIRM);
        assertEquals("secondary", InputActions.SECONDARY);
        assertEquals("cancel", InputActions.CANCEL);
        assertEquals("pause", InputActions.PAUSE);
        assertEquals("menu", InputActions.MENU);
        assertEquals("pointer.move", InputActions.POINTER_MOVE);
        assertEquals("pointer.down", InputActions.POINTER_DOWN);
        assertEquals("pointer.up", InputActions.POINTER_UP);
        assertEquals("pointer.scroll", InputActions.POINTER_SCROLL);
        for (String token : InputActions.MOVES) assertTrue(InputActions.isMove(token));
        assertFalse(InputActions.isMove(InputActions.CONFIRM));
        assertTrue(InputActions.isPointer(InputActions.POINTER_SCROLL));
        assertTrue(InputActions.isKnown("confirm"));
        assertFalse(InputActions.isKnown("fire"));
        assertFalse(InputActions.isKnown(null));
    }

    /* ---------------- 4.2 设备默认表 ---------------- */

    @Test public void defaultDeviceTableMapsEverySourceToTheSameToken() {
        InputSpec plain = InputSpec.fallback(1);
        /* 键盘 */
        for (String[] row : new String[][]{
                {"w", InputActions.MOVE_UP}, {"s", InputActions.MOVE_DOWN},
                {"a", InputActions.MOVE_LEFT}, {"d", InputActions.MOVE_RIGHT},
                {"enter", InputActions.CONFIRM}, {"numpad_enter", InputActions.CONFIRM},
                {"space", InputActions.CONFIRM}, {"escape", InputActions.CANCEL},
                {"p", InputActions.PAUSE}}) {
            assertEquals("keyboard " + row[0], row[1],
                    Keymap.tokenFor(plain, Keymap.keyCode(row[0]), false));
        }
        /* 遥控器 */
        assertEquals(InputActions.MOVE_UP, Keymap.tokenFor(plain, KeyEvent.KEYCODE_DPAD_UP, false));
        assertEquals(InputActions.CONFIRM, Keymap.tokenFor(plain, KeyEvent.KEYCODE_DPAD_CENTER, false));
        assertEquals(InputActions.CANCEL, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BACK, false));
        assertEquals(InputActions.PAUSE, Keymap.tokenFor(plain, KeyEvent.KEYCODE_MENU, false));
        /* 手柄 */
        assertEquals(InputActions.CONFIRM, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(InputActions.CANCEL, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_B, true));
        assertEquals(InputActions.PAUSE, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_START, true));
        assertEquals(InputActions.CANCEL, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_SELECT, true));
        assertEquals(InputActions.MOVE_RIGHT, Keymap.tokenFor(plain, KeyEvent.KEYCODE_DPAD_RIGHT, true));
        /* 手柄未声明的 L1 不产生动作；X 按 4.2 默认表是 menu（仅大厅上下文由路由层过滤） */
        assertNull(Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_L1, true));
        assertEquals(InputActions.MENU, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_X, true));
        /* 键名与键码互转 */
        for (String name : new String[]{"space", "j", "b", "w", "dpad_up", "button_a", "escape"}) {
            assertEquals(name, Keymap.keyName(Keymap.keyCode(name)));
        }
        assertEquals(-1, Keymap.keyCode("not_a_key"));
        assertNull(Keymap.keyName(12345));
    }

    /* ---------------- 旧 ArcadeInput 行为逐项对照 ---------------- */

    @Test public void legacyMapTablePreservesPerGameSpecialCases() {
        /* 俄罗斯方块：SPACE = 第二动作（直落），不是确认 */
        assertEquals(KeyEvent.KEYCODE_SPACE, ArcadeInput.map(3, KeyEvent.KEYCODE_SPACE, false));
        assertEquals(ArcadeInput.NONE, ArcadeInput.map(3, KeyEvent.KEYCODE_SPACE, true));
        assertEquals(InputActions.SECONDARY, Keymap.tokenFor(InputSpec.of(3), KeyEvent.KEYCODE_SPACE, false));
        /* 飞机大战：SPACE 仍是确认 */
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(12, KeyEvent.KEYCODE_SPACE, false));
        /* 小恐龙：遥控器方向键上 / 键盘 W 都是确认（跳跃），其他方向不变 */
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(9, KeyEvent.KEYCODE_DPAD_UP, false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(9, KeyEvent.KEYCODE_DPAD_UP, true));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(9, KeyEvent.KEYCODE_W, false));
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, ArcadeInput.map(9, KeyEvent.KEYCODE_DPAD_DOWN, false));
        assertEquals(InputActions.CONFIRM, Keymap.tokenFor(InputSpec.of(9), KeyEvent.KEYCODE_W, false));
        /* 坦克大战：键盘 J 是开火 / 确认；其他游戏 J 不产生动作 */
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(2, KeyEvent.KEYCODE_J, false));
        assertEquals(ArcadeInput.NONE, ArcadeInput.map(1, KeyEvent.KEYCODE_J, false));
        assertEquals(InputActions.CONFIRM, Keymap.tokenFor(InputSpec.of(2), KeyEvent.KEYCODE_J, false));
        /* 斗地主：B 是过牌第二动作（不是取消），手柄 B 同样不过早退回 */
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, ArcadeInput.map(8, KeyEvent.KEYCODE_B, false));
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, ArcadeInput.map(8, KeyEvent.KEYCODE_BUTTON_B, true));
        assertEquals(KeyEvent.KEYCODE_BUTTON_B, ArcadeInput.map(8, KeyEvent.KEYCODE_BUTTON_B, false));
        assertEquals(InputActions.SECONDARY, Keymap.tokenFor(InputSpec.of(8), KeyEvent.KEYCODE_B, false));
        assertEquals(KeyEvent.KEYCODE_BACK, ArcadeInput.map(1, KeyEvent.KEYCODE_BUTTON_B, true));
        /* 通用键位不变 */
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, ArcadeInput.map(1, KeyEvent.KEYCODE_A, false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(1, KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(KeyEvent.KEYCODE_BACK, ArcadeInput.map(8, KeyEvent.KEYCODE_ESCAPE, false));
        assertEquals(KeyEvent.KEYCODE_MENU, ArcadeInput.map(1, KeyEvent.KEYCODE_P, false));
        assertEquals(KeyEvent.KEYCODE_MENU, ArcadeInput.map(1, KeyEvent.KEYCODE_BUTTON_START, true));
        assertEquals(KeyEvent.KEYCODE_BACK, ArcadeInput.map(1, KeyEvent.KEYCODE_BUTTON_SELECT, false));
        assertEquals(ArcadeInput.NONE, ArcadeInput.map(2, KeyEvent.KEYCODE_BUTTON_L1, true));
        /* 交互协议步骤 3：键盘 M 默认映射为 menu（旧兼容壳翻回 KEYCODE_MENU） */
        assertEquals(InputActions.MENU, Keymap.tokenFor(InputSpec.of(1), KeyEvent.KEYCODE_M, false));
        assertEquals(KeyEvent.KEYCODE_MENU, ArcadeInput.map(1, KeyEvent.KEYCODE_M, false));
        assertEquals(InputActions.MENU, Keymap.tokenFor(InputSpec.of(1), KeyEvent.KEYCODE_BUTTON_X, true));
    }

    @Test public void nesIdRangeKeepsStandardDpadMapping() {
        int nesId = 14;
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, ArcadeInput.map(nesId, KeyEvent.KEYCODE_DPAD_UP, true));
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, ArcadeInput.map(nesId, KeyEvent.KEYCODE_DPAD_LEFT, true));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(nesId, KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(KeyEvent.KEYCODE_BACK, ArcadeInput.map(nesId, KeyEvent.KEYCODE_BACK, true));
        assertFalse(ArcadeInput.repeats(nesId, KeyEvent.KEYCODE_DPAD_UP));
    }

    /* ---------------- 4.3 repeat 只对声明动作生效 ---------------- */

    @Test public void repeatOnlyAppliesToDeclaredMoves() {
        for (int game : new int[]{0, 3, 6, 8}) {
            for (int key : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT}) {
                assertTrue("game " + game + " should repeat direction " + key,
                        ArcadeInput.repeats(game, key));
            }
            assertFalse("game " + game + " confirm never repeats",
                    ArcadeInput.repeats(game, KeyEvent.KEYCODE_DPAD_CENTER));
        }
        for (int game : new int[]{1, 2, 4, 5, 7, 9, 10, 11, 12, 13, 16, 18, 21, 22}) {
            assertFalse("game " + game + " does not declare repeat",
                    ArcadeInput.repeats(game, KeyEvent.KEYCODE_DPAD_UP));
        }
        assertFalse(ArcadeInput.repeats(11, KeyEvent.KEYCODE_DPAD_UP));
        assertTrue(ArcadeInput.repeats(6, KeyEvent.KEYCODE_DPAD_RIGHT));

        InputSpec filtered = InputSpec.builder(99)
                .actions(InputActions.CONFIRM, InputActions.SECONDARY, InputActions.MOVE_LEFT)
                .repeat(InputActions.CONFIRM, InputActions.SECONDARY, InputActions.MOVE_LEFT)
                .build();
        assertTrue(filtered.repeats(InputActions.MOVE_LEFT));
        assertFalse("confirm 即使写进 repeat 也丢弃", filtered.repeats(InputActions.CONFIRM));
        assertFalse("secondary 即使写进 repeat 也丢弃", filtered.repeats(InputActions.SECONDARY));
        assertEquals(1, filtered.repeat().size());
    }

    /* ---------------- 4.3 字段与 4.4 遥控器可玩自动派生 ---------------- */

    @Test public void inputSpecCarriesDeclaredFields() {
        InputSpec spec = InputSpec.builder(700)
                .actions(InputActions.MOVE_LEFT, InputActions.MOVE_RIGHT, InputActions.CONFIRM)
                .label(InputActions.CONFIRM, "发球")
                .repeat(InputActions.MOVE_LEFT)
                .pointer("drag", InputActions.CONFIRM, InputActions.POINTER_MOVE)
                .keymap(InputActions.CONFIRM, "keyboard:space")
                .pad(InputSpec.PAD_AUTO)
                .analog(true)
                .web("pointer", "Space", "Enter")
                .raw("nes", "A", "B")
                .build();
        assertEquals(700, spec.gameId());
        assertTrue(spec.hasAction(InputActions.CONFIRM));
        assertFalse(spec.hasAction(InputActions.SECONDARY));
        assertEquals("发球", spec.label(InputActions.CONFIRM, "确认"));
        assertEquals("确认", spec.label(InputActions.SECONDARY, "确认"));
        assertTrue(spec.repeats(InputActions.MOVE_LEFT));
        assertFalse(spec.repeats(InputActions.MOVE_RIGHT));
        assertEquals(InputSpec.MODE_DRAG, spec.pointer().mode);
        assertTrue(spec.pointer().needsPointer());
        assertTrue(spec.padAuto());
        assertTrue(spec.analog());
        assertEquals("pointer", spec.web().profile);
        assertEquals(2, spec.web().confirmKeys.size());
        assertEquals("nes", spec.raw().profile);
        assertEquals(2, spec.raw().codes.size());
        assertEquals(1, spec.keymap().get(InputActions.CONFIRM).size());
    }

    @Test public void remotePlayableIsDerivedFromDeclaration() {
        assertTrue(InputSpec.builder(1)
                .actions(InputActions.MOVE_LEFT, InputActions.MOVE_RIGHT, InputActions.CONFIRM, InputActions.CANCEL)
                .build().remotePlayable());
        assertFalse("secondary 未用 keymap 显式给出遥控器键位时不判遥控器可玩",
                InputSpec.builder(1)
                        .actions(InputActions.MOVE_LEFT, InputActions.CONFIRM, InputActions.SECONDARY)
                        .build().remotePlayable());
        assertTrue("keymap 显式给出遥控器键位后可判可玩",
                InputSpec.builder(1)
                        .actions(InputActions.CONFIRM, InputActions.SECONDARY)
                        .keymap(InputActions.SECONDARY, "remote:button_x")
                        .build().remotePlayable());
        assertFalse("纯指针玩法不判遥控器可玩",
                InputSpec.builder(1).actions(InputActions.POINTER_MOVE, InputActions.POINTER_DOWN)
                        .pointer("drag").build().remotePlayable());
        assertTrue("指针只是增强、仍有按键路径时可判可玩",
                InputSpec.builder(1)
                        .actions(InputActions.MOVE_LEFT, InputActions.MOVE_RIGHT, InputActions.CONFIRM)
                        .pointer("drag").build().remotePlayable());
        assertFalse("指针模式且没有任何按键路径时不可玩",
                InputSpec.builder(1).actions(InputActions.CANCEL).pointer("tap").build().remotePlayable());
        assertFalse("没有声明动作不可玩",
                InputSpec.builder(1).build().remotePlayable());
    }

    @Test public void metadataDerivationAndRegistryDeclarationsLineUp() {
        GameMetadata handheld = new GameMetadata(700, "示例", "E",
                GameMetadata.DEV_REMOTE | GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_CENTERED,
                GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM, null,
                GameMetadata.pad(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM, "旋转"));
        InputSpec derived = InputSpec.fromMetadata(handheld);
        assertTrue(derived.hasAction(InputActions.MOVE_UP));
        assertTrue(derived.hasAction(InputActions.CONFIRM));
        assertTrue(derived.hasAction(InputActions.CANCEL));
        assertFalse(derived.hasAction(InputActions.SECONDARY));
        assertEquals("旋转", derived.label(InputActions.CONFIRM, ""));
        assertEquals(InputSpec.PAD_AUTO, derived.pad());
        assertTrue(derived.repeat().isEmpty());
        assertTrue(derived.remotePlayable());

        GameMetadata withSecond = new GameMetadata(701, "双键示例", "E",
                GameMetadata.DEV_REMOTE | GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_IMMERSIVE,
                GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM | GameMetadata.NEED_SECOND_ACTION, null,
                GameMetadata.pad(GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM | GameMetadata.PAD_SECOND
                        | GameMetadata.PAD_START, "A", "B", GameMetadata.SECOND_KEY_B, "START"));
        InputSpec secondSpec = InputSpec.fromMetadata(withSecond);
        assertTrue(secondSpec.hasAction(InputActions.SECONDARY));
        assertEquals("B", secondSpec.label(InputActions.SECONDARY, ""));
        assertTrue(secondSpec.hasAction(InputActions.PAUSE));
        assertEquals("START", secondSpec.label(InputActions.PAUSE, ""));
        assertFalse("未显式映射遥控键位的 secondary 不判遥控可玩", secondSpec.remotePlayable());

        for (GameMetadata meta : GameRegistry.get().all()) {
            InputSpec spec = GameRegistry.get().spec(meta.id);
            assertNotNull("missing input spec for " + meta.name, spec);
            assertEquals(meta.id, spec.gameId());
            assertFalse("empty actions for " + meta.name, spec.actions().isEmpty());
        }
        assertEquals("直落", InputSpec.of(3).label(InputActions.SECONDARY, ""));
        assertTrue(InputSpec.of(3).repeats(InputActions.MOVE_LEFT));
        assertFalse(InputSpec.of(3).repeats(InputActions.CONFIRM));
        assertEquals("开火", InputSpec.of(2).label(InputActions.CONFIRM, ""));
        assertTrue(InputSpec.of(8).repeats(InputActions.MOVE_DOWN));
        assertEquals("确认", InputSpec.of(16).label(InputActions.CONFIRM, ""));
    }

    /* ---------------- 5.1 / 5.2 InputRouter + FocusModel ---------------- */

    @Test public void routerTranslatesFiveVerbsAgainstFocusModel() {
        RecordingModel model = new RecordingModel(3);
        InputRouter router = new InputRouter();

        assertEquals(InputRouter.VERB_NAV, InputRouter.verbOf(InputActions.MOVE_RIGHT));
        assertEquals(InputRouter.VERB_ACTIVATE, InputRouter.verbOf(InputActions.CONFIRM));
        assertEquals(InputRouter.VERB_BACK, InputRouter.verbOf(InputActions.CANCEL));
        assertEquals(InputRouter.VERB_POINTER, InputRouter.verbOf(InputActions.POINTER_MOVE));
        assertEquals(InputRouter.VERB_SCROLL, InputRouter.verbOf(InputActions.POINTER_SCROLL));
        assertEquals(InputRouter.VERB_NONE, InputRouter.verbOf(InputActions.PAUSE));
        assertEquals(InputRouter.VERB_NONE, InputRouter.verbOf(InputActions.SECONDARY));

        /* NAV */
        assertTrue(router.route(InputEvent.key(InputActions.MOVE_RIGHT, InputEvent.DOWN, "remote", 1), model));
        assertEquals(1, model.focus());
        assertFalse(router.route(InputEvent.key(InputActions.MOVE_RIGHT, InputEvent.UP, "remote", 2), model));
        assertEquals("抬手不移动焦点", 1, model.focus());

        /* ACTIVATE */
        assertTrue(router.route(InputEvent.key(InputActions.CONFIRM, InputEvent.DOWN, "keyboard", 3), model));
        assertEquals(1, model.lastActivated);

        /* POINTER hover / down / up：按下与抬起同一目标才激活 */
        assertFalse(router.route(InputEvent.pointer(InputActions.POINTER_MOVE, InputEvent.AXIS, "mouse", 350, 10, 4), model));
        assertEquals("未命中不动焦点", 1, model.focus());
        assertTrue(router.route(InputEvent.pointer(InputActions.POINTER_MOVE, InputEvent.AXIS, "mouse", 250, 10, 4), model));
        assertEquals(2, model.focus());
        assertTrue(router.route(InputEvent.pointer(InputActions.POINTER_DOWN, InputEvent.DOWN, "mouse", 20, 10, 5), model));
        assertEquals(0, model.focus());
        assertTrue(router.route(InputEvent.pointer(InputActions.POINTER_UP, InputEvent.UP, "mouse", 20, 10, 6), model));
        assertEquals(0, model.lastActivated);
        router.route(InputEvent.pointer(InputActions.POINTER_DOWN, InputEvent.DOWN, "mouse", 20, 10, 7), model);
        assertFalse("按下 A、抬起在 B 不触发",
                router.route(InputEvent.pointer(InputActions.POINTER_UP, InputEvent.UP, "mouse", 250, 10, 8), model));

        /* SCROLL */
        assertTrue(router.route(InputEvent.scroll(35f, "mouse", 9), model));
        assertEquals(35f, model.scrolled, 0f);

        /* BACK */
        assertTrue(router.route(InputEvent.key(InputActions.CANCEL, InputEvent.DOWN, "remote", 10), model));
        assertTrue(model.backCalled);
    }

    /* ---------------- 步骤 2 试点：GameCardMenu 的 FocusModel 适配器 ---------------- */

    @Test public void cardMenuFocusAdapterReusesExistingMenuLogic() {
        GameCardMenu menu = new GameCardMenu();
        RecordingHost host = new RecordingHost();
        GameCardMenuFocus focus = new GameCardMenuFocus(menu, host);
        menu.open(12);
        assertEquals(3, focus.count());
        assertEquals(GameCardMenu.ACT_ENTER, focus.focus());

        /* 上下左右与既有约定一致：上/左 = 前一个，下/右 = 后一个 */
        assertTrue(focus.move(0, -1));
        assertEquals(GameCardMenu.ACT_FAVORITE, focus.focus());
        assertFalse("到左端不环绕", focus.move(-1, 0));
        assertTrue(focus.move(0, 1));
        assertEquals(GameCardMenu.ACT_ENTER, focus.focus());
        assertTrue(focus.move(1, 0));
        assertEquals(GameCardMenu.ACT_REMOVE, focus.focus());
        assertTrue(host.changed > 0);

        /* 激活复用 GameCardMenu.activate()，结果与 gameId 交回宿主 */
        focus.focus(GameCardMenu.ACT_ENTER);
        assertTrue(focus.activate(focus.focus()));
        assertEquals(GameCardMenu.RESULT_ENTER, host.result);
        assertEquals(12, host.gameId);

        /* 指针命中原有几何 */
        float x = GameCardMenu.buttonLeft(2, 3) + GameCardMenu.BTN_W / 2f;
        float y = GameCardMenu.BTN_TOP + GameCardMenu.BTN_H / 2f;
        assertEquals(GameCardMenu.ACT_REMOVE, focus.hit(x, y));
        assertEquals(-1, focus.hit(10f, 10f));

        /* 退出确认态只有两个按钮，命中与数量跟着变 */
        menu.open(12);
        menu.move(1);
        menu.activate();
        assertEquals(2, focus.count());
        assertEquals("确定移除", menu.label(0, false));

        /* 返回/点外面交给宿主关闭 */
        assertTrue(focus.back());
        assertTrue(host.dismissed);

        /* 与 InputRouter 联通：方向 → NAV，确认 → ACTIVATE */
        menu.open(12);
        InputRouter router = new InputRouter();
        assertTrue(router.route(InputEvent.key(InputActions.MOVE_LEFT, InputEvent.DOWN, "remote", 1), focus));
        assertEquals(GameCardMenu.ACT_FAVORITE, menu.index());
        assertTrue(router.route(InputEvent.key(InputActions.CONFIRM, InputEvent.DOWN, "remote", 2), focus));
        assertEquals(GameCardMenu.RESULT_TOGGLE_FAVORITE, host.result);
        menu.close();
        assertFalse(focus.move(1, 0));
        assertEquals(-1, focus.focus());
    }

    private static final class RecordingHost implements GameCardMenuFocus.Host {
        int result = -1, gameId = -1, changed;
        boolean dismissed;

        @Override public void activateResult(int result, int gameId) {
            this.result = result;
            this.gameId = gameId;
        }
        @Override public void dismiss() { dismissed = true; }
        @Override public void changed() { changed++; }
    }

    /** 极简 FocusModel：一排 count 项，每项宽 100 设计像素。 */
    private static final class RecordingModel implements FocusModel {
        final int count;
        int focus;
        int lastActivated = -1;
        boolean backCalled;
        float scrolled;

        RecordingModel(int count) { this.count = count; }

        @Override public int count() { return count; }
        @Override public int focus() { return focus; }
        @Override public void focus(int index) { if (index >= 0 && index < count) focus = index; }
        @Override public boolean move(int dx, int dy) {
            int next = focus + dx + dy;
            if (next < 0 || next >= count || next == focus) return false;
            focus = next;
            return true;
        }
        @Override public boolean activate(int index) {
            if (index < 0 || index >= count) return false;
            lastActivated = index;
            return true;
        }
        @Override public int hit(float x, float y) {
            int index = (int) Math.floor(x / 100f);
            return index >= 0 && index < count ? index : -1;
        }
        @Override public boolean scroll(float dy) { scrolled += dy; return true; }
        @Override public boolean back() { backCalled = true; return true; }
    }
}
