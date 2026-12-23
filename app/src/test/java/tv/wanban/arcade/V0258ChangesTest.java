package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.hall.GameCardMenu;
import tv.wanban.core.input.ArcadeInput;
import tv.wanban.service.nes.NesGameModule;

/**
 * v0.2.5.8：两处小修。
 *
 * <p>1) 修法A：暂停卡片可见时，手柄摇杆方向归面板（不再被 NES 电平采样分支吞掉）。
 * 2) 1219 反馈「移除确认后没删除」：卡片菜单进确认态时焦点必须落在「确定移除」，
 * 离开确认态复位，避免用户第二次按 OK 落到「取消」。
 */
public class V0258ChangesTest {

    private static final String ID = "tv.wanban.web.dino";
    /** FC 清单里的字符串 id（v0.5.0 起不再有 FIRST_ID 号段）。 */
    private static final String FC_ID = "contra";

    @Test public void removeNeedsExplicitSecondConfirm() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(1); // 进入游戏 -> 移除游戏
        assertEquals("第一次按 OK 只切确认态，不许直接删",
                GameCardMenu.RESULT_NONE, menu.activate());
        assertEquals("确认态左侧必须是「确定移除」", "确定移除", menu.label(0, false));
    }

    @Test public void confirmFocusLandsOnRemoveButton() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(1);
        menu.activate();
        assertEquals("确认态默认焦点必须在「确定移除」，再按一次 OK 就该真删",
                GameCardMenu.RESULT_CONFIRM_REMOVE, menu.activate());
    }

    @Test public void cancelLeavesConfirmStateButKeepsMenu() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(1);
        menu.activate();
        menu.move(1); // 焦点右移到「取消」
        assertEquals(GameCardMenu.RESULT_CANCEL_REMOVE, menu.activate());
        assertTrue("取消后菜单不关", menu.visible());
        assertEquals("取消后要退出确认态，回到三按钮", "收藏", menu.label(0, false));
        assertEquals("焦点回到「移除游戏」，可以再试", 3, menu.count());
    }

    @Test public void confirmRemovalAlsoResetsState() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        menu.move(1);
        menu.activate();
        assertEquals(GameCardMenu.RESULT_CONFIRM_REMOVE, menu.activate());
        assertFalse("确认删除后不能再停在确认态", "确定移除".equals(menu.label(0, false)));
    }

    @Test public void padMenuStartsWithEnterFocused() {
        GameCardMenu menu = new GameCardMenu();
        menu.open(ID);
        assertEquals("开场焦点在「进入游戏」，误触不会删档", "进入游戏", menu.label(1, false));
    }

    @Test public void nesDpadStillMapsToDpadForPanel() {
        assertEquals("NES 屏的手柄十字键必须原样给 DPAD_UP，暂停面板靠它移动",
                KeyEvent.KEYCODE_DPAD_UP,
                ArcadeInput.map(FC_ID, KeyEvent.KEYCODE_DPAD_UP, true));
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT,
                ArcadeInput.map(FC_ID, KeyEvent.KEYCODE_DPAD_LEFT, true));
        assertEquals("A 键在面板上等同 OK", KeyEvent.KEYCODE_DPAD_CENTER,
                ArcadeInput.map(FC_ID, KeyEvent.KEYCODE_BUTTON_A, true));
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
