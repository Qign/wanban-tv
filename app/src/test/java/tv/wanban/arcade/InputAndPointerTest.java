package tv.wanban.arcade;

import android.view.KeyEvent;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.core.ui.GameViewport;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.web.WebGameModule;

/**
 * Input / hall pointer regressions, using Android stubs (not hardware simulation).
 *
 * <p>v0.4.2：内置 Java 小游戏（贪吃蛇、坦克大战、俄罗斯方块、2048、打砖块、五子棋、推箱子、
 * 斗地主·练习、天天过马路、飞机大战、黄金矿工）已整体移出主包，原先针对这些玩法规则与
 * 鼠标操作的用例一并删除；这里只保留大厅卡片命中、通用键位与设备能力断言。
 */
public class InputAndPointerTest {

    private static final String DINO = WebGameModule.DINO_ID;

    @Test public void mappingsPreservePerGameShortcutsAndControllerFaceButtons() {
        /* 小恐龙（网页封装）仍在册：方向键上是确认（跳跃），其余走通用键位。v0.5.0：id 为字符串。 */
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(DINO, KeyEvent.KEYCODE_DPAD_UP, false));
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, ArcadeInput.map(DINO, KeyEvent.KEYCODE_A, false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map(DINO, KeyEvent.KEYCODE_BUTTON_A, true));
        assertEquals(KeyEvent.KEYCODE_BACK, ArcadeInput.map(DINO, KeyEvent.KEYCODE_ESCAPE, false));
        assertEquals(ArcadeInput.NONE, ArcadeInput.map(DINO, KeyEvent.KEYCODE_BUTTON_L1, true));
        assertFalse(ArcadeInput.repeats(DINO, KeyEvent.KEYCODE_DPAD_UP));
        assertFalse(ArcadeInput.repeats(DINO, KeyEvent.KEYCODE_DPAD_CENTER));
        assertTrue(ArcadeInput.repeats(InputSpec.HALL, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertFalse(ArcadeInput.repeats(InputSpec.HALL, KeyEvent.KEYCODE_DPAD_CENTER));
        /* v0.4.2：移出的 Java 小游戏不再有专属键位覆盖，未注册 id 的空格走默认确认 */
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map("retired.tetris", KeyEvent.KEYCODE_SPACE, false));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ArcadeInput.map("retired.plane", KeyEvent.KEYCODE_SPACE, false));
    }

    @Test public void aliasKeysAndMultipleDevicesReleaseIndependently() {
        ArcadeInput input = new ArcadeInput();
        input.press(1, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_DPAD_UP);
        input.press(2, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP);
        input.release(1, KeyEvent.KEYCODE_W);
        assertEquals(-1f, input.y(), 0f);
        input.press(1, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_DPAD_DOWN);
        assertEquals(0f, input.y(), 0f);
        input.release(2, KeyEvent.KEYCODE_DPAD_UP);
        assertEquals(1f, input.y(), 0f);
        input.clear();
        assertEquals(0f, input.y(), 0f);
        assertFalse(input.isHeld(KeyEvent.KEYCODE_DPAD_DOWN));
    }

    @Test public void letterboxedPointerHitsEveryCardAndRejectsGaps() {
        GameViewport v = new GameViewport();
        for (int[] size : new int[][]{{1920, 1080}, {1600, 1200}, {1280, 720}}) {
            v.resize(size[0], size[1]);
            for (int slot = 0; slot < GameCatalog.slots(); slot++) {
                float rawX = v.left + (GameCatalog.cardX(slot) + GameCatalog.CARD_W * 0.5f) * v.scale;
                float rawY = v.top + (GameCatalog.cardY(slot) + GameCatalog.CARD_H * 0.5f) * v.scale;
                assertEquals(slot, GameCatalog.cardAt(v.x(rawX), v.y(rawY), 0f));
            }
            assertEquals(-1, GameCatalog.cardAt(v.x(0), v.y(0), 0f));
        }
        /* v0.2.6.4: the v4 four-column grid leaves a CARD_GAP_X gutter between cards and a
           CARD_GAP_Y gap between rows; both dead zones must reject the hit. */
        assertEquals(-1, GameCatalog.cardAt(
                GameCatalog.CARD_LEFT + GameCatalog.CARD_W + GameCatalog.CARD_GAP_X / 2f,
                GameCatalog.cardY(0) + GameCatalog.CARD_H / 2f, 0f));
        assertEquals(-1, GameCatalog.cardAt(GameCatalog.CARD_LEFT + GameCatalog.CARD_W / 2f,
                GameCatalog.cardY(0) + GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y / 2f, 0f));
        /* 在册的网页应用：鼠标可点；已移出的 Java 小游戏 8 / 12 / 13 不再有卡片与设备能力。 */
        assertTrue(GameCatalog.mouse(WebGameModule.DINO_ID));
        assertTrue(GameCatalog.mouse(WebGameModule.GAMES_ON_TV_ID));
        assertEquals(0, GameCatalog.devices("retired.gomoku") & GameCatalog.REMOTE);
        assertEquals(0, GameCatalog.devices("retired.tank") & GameCatalog.REMOTE);
        assertFalse(GameCatalog.immersive("retired.gomoku"));
        assertFalse(GameCatalog.mouse("retired.plane"));
        assertEquals(-1, GameCatalog.slotOfGame("retired.snake"));
        assertEquals(-1, GameCatalog.slotOfGame("retired.gomoku"));
    }

    @Test public void dinosaurIsTheWebGameInsteadOfANativeOne() {
        /* v0.2.5.1: 原生恐龙删除，改成内嵌网页 https://dinosaur.game/zh/dinosaur-game */
        assertTrue(WebGameModule.isWeb(DINO));
        assertEquals("https://dinosaur.game/zh/dinosaur-game", WebGameModule.url(DINO));
        assertFalse(WebGameModule.isWeb("retired.snake"));
        assertEquals(-1, GameCatalog.slotOfGame("retired.snake"));
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
