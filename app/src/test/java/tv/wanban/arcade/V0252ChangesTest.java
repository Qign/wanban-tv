package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.hall.GameCardMenu;

/**
 * v0.2.5.2 unit coverage: the hall card menu that the 1219 remote-menu key opens.
 *
 * <p>已安装的游戏按菜单键弹卡片详情，三个按钮（收藏/取消收藏 · 进入游戏 · 移除游戏），
 * 点"移除游戏"先切二次确认，确认才真正删除；焦点默认停在"进入游戏"，左右不环绕。
 */
public class V0252ChangesTest {

    private static final String ID = "tv.wanban.web.dino";

    @Test public void menuOpensOnEnterWithThreeActions() {
        GameCardMenu menu = new GameCardMenu();
        assertFalse(menu.visible());
        menu.open(ID);
        assertTrue(menu.visible());
        assertEquals(ID, menu.gameId());
        assertEquals("菜单键呼出后焦点必须在进入游戏上", GameCardMenu.ACT_ENTER, menu.index());
        assertEquals(3, menu.count());
        assertFalse("一打开不能已经是确认态", menu.confirming());
    }

    @Test public void labelsFollowTheFavoriteState() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        assertEquals("收藏", menu.label(GameCardMenu.ACT_FAVORITE, false));
        assertEquals("取消收藏", menu.label(GameCardMenu.ACT_FAVORITE, true));
        assertEquals("进入游戏", menu.label(GameCardMenu.ACT_ENTER, false));
        assertEquals("移除游戏", menu.label(GameCardMenu.ACT_REMOVE, false));
    }

    @Test public void focusWalksTheRowWithoutWrapping() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(-1);
        assertEquals("已经是第一个按钮，左移不动", GameCardMenu.ACT_FAVORITE, menu.index());
        menu.move(1);
        assertEquals(GameCardMenu.ACT_ENTER, menu.index());
        menu.move(1);
        assertEquals(GameCardMenu.ACT_REMOVE, menu.index());
        menu.move(1);
        assertEquals("已经是最后一个按钮，右移不动", GameCardMenu.ACT_REMOVE, menu.index());
    }

    @Test public void enterAndFavoriteReturnTheirOwnCodes() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        assertEquals(GameCardMenu.RESULT_ENTER, menu.activate());

        menu.open(ID);
        menu.move(-1);
        assertEquals(GameCardMenu.RESULT_TOGGLE_FAVORITE, menu.activate());
    }

    @Test public void removeNeedsASecondConfirm() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(1);
        menu.move(1);
        assertEquals(GameCardMenu.ACT_REMOVE, menu.index());

        assertEquals("第一次按只是切到确认态，不许直接删",
                GameCardMenu.RESULT_NONE, menu.activate());
        assertTrue(menu.confirming());
        assertEquals("v0.2.5.8: 确认态默认停在「确定移除」上，再按一次 OK 就真删", 0, menu.index());
        assertEquals(2, menu.count());
        assertEquals("确定移除", menu.label(0, false));
        assertEquals("取消", menu.label(1, false));

        menu.open(ID);
        menu.move(1);
        menu.move(1);
        menu.activate();
        menu.move(1);
        assertEquals(1, menu.index());
        assertEquals("确认态右移到「取消」再按就只是取消",
                GameCardMenu.RESULT_CANCEL_REMOVE, menu.activate());
        assertTrue("取消后必须退出确认态", !menu.confirming());

        menu.open(ID);
        menu.move(1);
        menu.move(1);
        menu.activate();
        assertEquals("确认态按下确定才真的移除",
                GameCardMenu.RESULT_CONFIRM_REMOVE, menu.activate());
    }

    @Test public void closeDropsEveryFlag() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(1);
        menu.move(1);
        menu.activate();
        assertTrue(menu.confirming());
        menu.close();
        assertFalse(menu.visible());
        assertFalse(menu.confirming());
        assertNull(menu.gameId());
        assertEquals(GameCardMenu.ACT_ENTER, menu.index());
        assertEquals("关掉的弹层不再响应确认", GameCardMenu.RESULT_NONE, menu.activate());
    }

    @Test public void touchesHitTheButtonsAndOutsideCloses() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        int n = menu.count();
        for (int i = 0; i < n; i++) {
            float x = GameCardMenu.buttonLeft(i, n) + GameCardMenu.BTN_W / 2f;
            float y = GameCardMenu.BTN_TOP + GameCardMenu.BTN_H / 2f;
            assertEquals(i, menu.itemAt(x, y));
            assertEquals(i, menu.tapAt(x, y));
            assertEquals("点谁焦点就跟到谁", i, menu.index());
        }
        assertEquals("面板内的空白处不算外面", -1, menu.itemAt(640f, 200f));
        assertFalse(menu.outside(640f, 360f));
        assertTrue("面板外一点要能关闭", menu.outside(20f, 20f));
        assertTrue(menu.outside(1240f, 700f));
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
