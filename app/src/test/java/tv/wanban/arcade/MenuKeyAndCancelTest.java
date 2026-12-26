package tv.wanban.arcade;

import static org.junit.Assert.*;

import android.view.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import tv.wanban.core.input.Keymap;
import tv.wanban.core.input.MenuKeyPolicy;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;

/**
 * 2026-12-26 菜单键与返回键口径收口（C-03 §4.1/§4.2/§6，F-01 §四）：
 * - 遥控器菜单键映射 {@code menu}，不再映射 {@code pause}；
 * - 游戏内声明 {@code menu} 才交应用，未声明无触发（不弹大厅暂停面板）；
 * - 大厅菜单键仍为卡片详情；暂停面板开着时菜单键不送游戏；
 * - keymap 不得把返回键 / 菜单键改绑给其它 token，保证返回兜底入口稳定。
 */
public class MenuKeyAndCancelTest {
    private static InputSpec appWith(String... actions) {
        return InputSpec.builder("com.example.test").actions(actions).build();
    }

    @Test public void remoteMenuKeyResolvesToMenuTokenNotPause() {
        InputSpec plain = appWith("move.left", "confirm");
        assertEquals(InputActions.MENU, Keymap.tokenFor(plain, KeyEvent.KEYCODE_MENU, false));
        assertEquals(InputActions.MENU, Keymap.tokenFor(plain, KeyEvent.KEYCODE_MENU, true));
        /* pause 保留给键盘 P / 手柄 START / 遥控器上的 START 按钮 */
        assertEquals(InputActions.PAUSE, Keymap.tokenFor(plain, KeyEvent.KEYCODE_P, false));
        assertEquals(InputActions.PAUSE, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_START, true));
        assertEquals(InputActions.PAUSE, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BUTTON_START, false));
        assertEquals(InputActions.CANCEL, Keymap.tokenFor(plain, KeyEvent.KEYCODE_BACK, false));
    }

    @Test public void menuKeyPolicyFollowsDeclarationAndContext() {
        InputSpec declared = appWith("move.left", "confirm", "menu");
        InputSpec undeclared = appWith("move.left", "confirm");

        /* 大厅：菜单键 = 卡片详情 */
        assertEquals(MenuKeyPolicy.HALL_DETAIL, MenuKeyPolicy.resolve(undeclared, true, false, false));

        /* 游戏内声明 menu：交应用 */
        assertEquals(MenuKeyPolicy.TO_APP, MenuKeyPolicy.resolve(declared, false, false, false));
        /* 未声明：无触发（IGNORE），绝不弹暂停 */
        assertEquals(MenuKeyPolicy.IGNORE, MenuKeyPolicy.resolve(undeclared, false, false, false));
        /* 大厅暂停面板开着：即使声明了 menu 也不发给游戏 */
        assertEquals(MenuKeyPolicy.IGNORE, MenuKeyPolicy.resolve(declared, false, true, false));
        /* 手柄 X 游戏内按约定不生效 */
        assertEquals(MenuKeyPolicy.IGNORE, MenuKeyPolicy.resolve(declared, false, false, true));
    }

    @Test public void keymapCannotStealBackOrMenuPhysicalKeys() {
        InputSpec evil = InputSpec.builder("com.example.evil")
                .actions("move.left", "confirm", "secondary")
                .keymap("secondary", "remote:back", "remote:menu", "keyboard:back", "keyboard:menu")
                .build();
        assertEquals(InputActions.CANCEL, Keymap.tokenFor(evil, KeyEvent.KEYCODE_BACK, false));
        assertEquals(InputActions.MENU, Keymap.tokenFor(evil, KeyEvent.KEYCODE_MENU, false));

        InputSpec normal = InputSpec.builder("com.example.normal")
                .actions("cancel", "menu")
                .keymap("cancel", "remote:back").keymap("menu", "remote:menu")
                .build();
        assertEquals(InputActions.CANCEL, Keymap.tokenFor(normal, KeyEvent.KEYCODE_BACK, false));
        assertEquals(InputActions.MENU, Keymap.tokenFor(normal, KeyEvent.KEYCODE_MENU, false));
    }

    @Test public void hostRoutingCodeDoesNotOpenPauseForUndeclaredMenu() throws Exception {
        String view = readMain("tv/wanban/core/hall/ArcadeView.java");
        String deliver = methodBody(view, "public boolean deliverMenuKey(KeyEvent event)");
        assertNotNull(deliver);
        /* deliverMenuKey 的 DEX 分支必须交给 menu token 判定，不得再直接 openPause() */
        assertFalse("deliverMenuKey 不应再调用 openPause()", deliver.contains("openPause("));
        assertTrue(deliver.contains("InputActions.MENU"));

        String down = methodBody(view, "private boolean handleControllerKeyDown(");
        assertNotNull(down);
        int menuIdx = down.indexOf("if(InputActions.MENU.equals(token))");
        int dexIdx = down.indexOf("if(dexRuntime.isApp(screen))", menuIdx);
        assertTrue(menuIdx > 0 && dexIdx > menuIdx);
        String menuBlock = down.substring(menuIdx, dexIdx);
        assertFalse("onKeyDown 的 menu 分支不得弹 openPause()", menuBlock.contains("openPause("));
        assertTrue(menuBlock.contains("MenuKeyPolicy.resolve"));
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) return null;
        int brace = source.indexOf('{', start);
        if (brace < 0) return null;
        int depth = 0;
        for (int i = brace; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return source.substring(brace, i + 1);
            }
        }
        return null;
    }

    private static String readMain(String rel) throws Exception {
        String[] prefixes = {"app/src/main/java/", "src/main/java/"};
        for (String p : prefixes) {
            File f = new File(p + rel);
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        throw new AssertionError("找不到源码文件: " + rel);
    }
}
