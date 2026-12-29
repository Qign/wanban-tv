package tv.wanban.core.hall;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.arcade.TestWebApps;
import tv.wanban.core.ui.UiTokens;

/**
 * 0.5.2.5 反馈 1 / 3 / 7 纯逻辑回归：顶部 Tab 焦点与页面解耦、市场源切换按钮焦点链、
 * 自定义源页签确认切换、暂停面板按 DS-05 槽位摆放。
 * 放在 tv.wanban.core.hall 包内以便直接覆盖 HallModel / HallFocusModel 的包私有状态方法。
 */
public class HallFocusFeedbackTest {

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }

    private static final class FakeHost implements HallFocusModel.Host {
        final HallModel hall;
        int tabCount;
        int lastTabActivated = -1;
        int searchActivated;
        int sourceButtonActivations;
        int cardActivated = -1;
        int musicActivated;
        boolean musicHit;

        FakeHost(HallModel hall, int tabCount) {
            this.hall = hall;
            this.tabCount = tabCount;
        }

        @Override public int tabAt(float x, float y) { return -1; }
        @Override public boolean searchAt(float x, float y) { return false; }
        @Override public boolean musicAt(float x, float y) { return musicHit; }
        @Override public void activateMusic() { musicActivated++; }
        @Override public boolean sourceButtonAt(float x, float y) { return false; }
        @Override public void activateSourceButton() { sourceButtonActivations++; }
        @Override public int sourceTabAt(float x, float y) { return -1; }
        @Override public int sourceTabCount() { return tabCount; }
        @Override public int cardAt(float x, float y) { return -1; }
        @Override public void activateTab(int tab) { lastTabActivated = tab; hall.setTab(tab); }
        @Override public void activateSearch() { searchActivated++; }
        @Override public void activateCard(int card) { cardActivated = card; }
        @Override public boolean scrollBy(float dy) { return false; }
        @Override public void changed() { }
    }

    @Test public void topTabLeftRightOnlyMovesFocusUntilConfirm() {
        HallModel hall = new HallModel("");
        hall.setTab(HallModel.TAB_MINE);
        hall.setTabFocused(true);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);

        assertTrue(model.move(1, 0));
        assertEquals("右移到市场只改顶栏焦点，当前页面仍是「我的」", HallModel.TAB_MINE, hall.tab());
        assertEquals("焦点框落在市场 Tab 上", HallModel.TAB_MARKET, model.focus());
        assertEquals(-1, host.lastTabActivated);

        assertTrue(model.move(1, 0));
        assertEquals("继续右移到设置仍不切页", HallModel.TAB_MINE, hall.tab());
        assertEquals(HallModel.TAB_SETTINGS, model.focus());

        assertTrue(model.activate(model.focus()));
        assertEquals("按确认键后才真正切到设置页", HallModel.TAB_SETTINGS, hall.tab());
        assertEquals(HallModel.TAB_SETTINGS, host.lastTabActivated);
        assertFalse(hall.tabFocused());
    }

    @Test public void topSearchButtonStillOpensSearchOnConfirm() {
        HallModel hall = new HallModel("");
        hall.setTab(HallModel.TAB_MINE);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);
        model.focus(HallFocusModel.SEARCH_INDEX);
        assertEquals(HallFocusModel.SEARCH_INDEX, model.focus());
        assertEquals("移动焦点到搜索按钮不改变页面", HallModel.TAB_MINE, hall.tab());
        model.activate(HallFocusModel.SEARCH_INDEX);
        assertEquals(1, host.searchActivated);
    }

    @Test public void mineFocusChainGoesTopToLiveButtonToCards() {
        HallModel hall = new HallModel("");
        hall.setMineIds(new String[] {"a", "b", "c", "d", "e", "f", "g", "h"});
        hall.setTab(HallModel.TAB_MINE);
        hall.setTabFocused(true);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);

        model.move(0, 1);
        assertTrue("「我的」Tab 下按 ↓ 先落直播入口", hall.liveButtonFocused());
        assertFalse(hall.tabFocused());
        assertEquals(HallFocusModel.TOP_ITEM_COUNT, model.focus());

        model.move(1, 0);
        assertTrue("直播入口左右不滑走", hall.liveButtonFocused());
        model.activate(model.focus());
        assertEquals("确认键直接进入直播页", 1, host.sourceButtonActivations);

        model.move(0, 1);
        assertFalse("再按 ↓ 落到首卡", hall.liveButtonFocused());
        assertEquals(0, hall.cardIndex());
        model.move(0, -1);
        assertTrue("首节首卡按 ↑ 回到直播入口", hall.liveButtonFocused());
        model.move(0, -1);
        assertTrue("直播入口再按 ↑ 回到顶栏 Tab", hall.tabFocused());
        assertEquals(HallModel.TAB_MINE, hall.focusedTab());
    }

    @Test public void marketFocusChainGoesTopToSourceButtonToCards() {
        HallModel hall = new HallModel("");
        hall.setMarketIds(new String[] {"a", "b", "c", "d", "e", "f", "g", "h"});
        hall.setTab(HallModel.TAB_MARKET);
        hall.setTabFocused(true);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);

        model.move(0, 1);
        assertTrue("市场 Tab 下按 ↓ 先落源切换按钮", hall.sourceButtonFocused());
        assertFalse(hall.tabFocused());
        assertEquals(HallFocusModel.TOP_ITEM_COUNT, model.focus());

        model.move(1, 0);
        assertTrue("源切换按钮左右不滑走，按确认键弹源列表", hall.sourceButtonFocused());
        model.activate(model.focus());
        assertEquals(1, host.sourceButtonActivations);

        model.move(0, 1);
        assertFalse("源切换按钮再按 ↓ 离开按钮落到首卡", hall.sourceButtonFocused());
        assertTrue(model.focus() > HallFocusModel.TOP_ITEM_COUNT);
        assertEquals("卡片焦点仍在首张卡", 0, hall.cardIndex());

        model.move(0, -1);
        assertTrue("首节首卡按 ↑ 回到源切换按钮", hall.sourceButtonFocused());
        model.move(0, -1);
        assertFalse(hall.sourceButtonFocused());
        assertTrue("源切换按钮再按 ↑ 回到市场顶栏 Tab", hall.tabFocused());
        assertEquals(HallModel.TAB_MARKET, hall.focusedTab());
    }

    @Test public void marketSourceTabsOnlySwitchOnConfirm() {
        HallModel hall = new HallModel("");
        hall.setMarketIds(new String[] {"a", "b", "c"});
        hall.setMarketTabs(new String[] {"全部", "动作", "益智"}, 0);
        hall.setTab(HallModel.TAB_MARKET);
        FakeHost host = new FakeHost(hall, 3);
        HallFocusModel model = new HallFocusModel(hall, host);

        hall.setSourceTabFocused(true);
        model.move(1, 0);
        assertEquals("源页签左右也只动焦点", 0, hall.sourceTab());
        assertEquals(1, hall.focusedSourceTab());
        model.activate(model.focus());
        assertEquals("确认后切到动作页签", 1, hall.sourceTab());
        assertFalse(hall.sourceTabFocused());
        assertEquals(0, hall.cardIndex());
    }

    @Test public void musicChipJoinsTopBarFocusAndOpensPanelOnConfirm() {
        HallModel hall = new HallModel("");
        hall.setMineIds(new String[] {"a"});
        hall.setTab(HallModel.TAB_MINE);
        hall.setTabFocused(true);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);

        model.focus(HallModel.TAB_SETTINGS);
        assertTrue("无队列：设置右移直接到搜索", model.move(1, 0));
        assertEquals(HallFocusModel.SEARCH_INDEX, model.focus());
        assertTrue("无队列：搜索左移回到设置", model.move(-1, 0));
        assertEquals(HallModel.TAB_SETTINGS, model.focus());

        hall.setMusicSlot(true);
        assertTrue("有队列：设置右移到音乐条", model.move(1, 0));
        assertEquals(HallFocusModel.MUSIC_INDEX, model.focus());
        assertTrue(model.move(1, 0));
        assertEquals(HallFocusModel.SEARCH_INDEX, model.focus());
        assertTrue(model.move(-1, 0));
        assertEquals(HallFocusModel.MUSIC_INDEX, model.focus());
        assertTrue(model.move(-1, 0));
        assertEquals("音乐条左移到设置", HallModel.TAB_SETTINGS, model.focus());

        model.move(1, 0);
        assertTrue("音乐条上按 OK 打开音乐控制面板", model.activate(model.focus()));
        assertEquals(1, host.musicActivated);
        assertEquals("打开面板不切页", HallModel.TAB_MINE, hall.tab());

        host.musicHit = true;
        assertEquals("点击顶栏音乐条命中音乐槽位", HallFocusModel.MUSIC_INDEX, model.hit(10f, 10f));
        model.focus(HallFocusModel.MUSIC_INDEX);
        assertTrue("v0.5.5.5：音乐条按 ↓ 直接落当前页网格首卡", model.move(0, 1));
        assertFalse(hall.tabFocused());
        assertFalse(hall.musicFocused());
        assertEquals(0, hall.cardIndex());
        model.focus(HallFocusModel.MUSIC_INDEX);
        hall.setMusicSlot(false);
        assertFalse("队列清空后音乐焦点被清理", hall.musicFocused());
    }

    @Test public void musicChipDoesNotStealVerticalNavigationFromTabs() {
        HallModel hall = new HallModel("");
        hall.setMineIds(new String[] {"a", "b"});
        hall.setTab(HallModel.TAB_MINE);
        hall.setTabFocused(true);
        hall.setMusicSlot(true);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);

        model.focus(HallModel.MUSIC_INDEX);
        assertEquals(HallFocusModel.MUSIC_INDEX, model.focus());
        assertTrue("v0.5.5.5：音乐条上按 ↓ 落当前页首卡", model.move(0, 1));
        assertFalse(hall.tabFocused());
        assertEquals(0, hall.cardIndex());
        model.focus(HallModel.MUSIC_INDEX);
        assertTrue(model.move(1, 0));
        assertEquals(HallFocusModel.SEARCH_INDEX, model.focus());
        assertTrue(model.move(1, 0));
        assertEquals("搜索右移回绕到我的", 0, model.focus());
    }

    @Test public void searchDownDropsIntoGridBelow() {
        HallModel hall = new HallModel("");
        hall.setMineIds(new String[] {"a", "b", "c", "d", "e", "f", "g"});
        hall.setTab(HallModel.TAB_MINE);
        FakeHost host = new FakeHost(hall, 0);
        HallFocusModel model = new HallFocusModel(hall, host);

        model.focus(HallFocusModel.SEARCH_INDEX);
        assertTrue(hall.searchFocused());
        assertEquals(HallFocusModel.SEARCH_INDEX, model.focus());
        assertTrue("v0.5.5.6：顶栏搜索选中按 ↓ 落下方网格首卡", model.move(0, 1));
        assertFalse(hall.tabFocused());
        assertFalse("离开顶栏后搜索焦点一并清掉", hall.searchFocused());
        assertEquals(0, hall.cardIndex());
        assertEquals(HallFocusModel.TOP_ITEM_COUNT + 1, model.focus());
        assertTrue("落格后左右移动正常", model.move(1, 0));
        assertEquals(1, hall.cardIndex());

        /* 市场页同理：搜索按 ↓ 直接落首卡，不回弹到顶栏。 */
        hall.setMarketIds(new String[] {"m0", "m1"});
        hall.setTab(HallModel.TAB_MARKET);
        model.focus(HallFocusModel.SEARCH_INDEX);
        assertTrue(model.move(0, 1));
        assertFalse(hall.tabFocused());
        assertEquals(0, hall.cardIndex());
        assertEquals(HallFocusModel.TOP_ITEM_COUNT + 1, model.focus());
    }

    @Test public void pauseDialogGridGeometryAndLabelsMatchDs05() {
        String[] expected = {
                "返回大厅·保留", "重新开始", "",
                "音效", "继续", "返回大厅",
                "手机手柄", "虚拟按键", ""
        };
        assertEquals(expected.length, PauseDialog.layout().length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals("slot " + i, expected[i], PauseDialog.layout()[i]);
        }
        float colStep1 = PauseDialog.centerX(1) - PauseDialog.centerX(0);
        float colStep2 = PauseDialog.centerX(2) - PauseDialog.centerX(1);
        assertEquals("九宫格三列等距", colStep1, colStep2, 0.01f);
        assertEquals("九宫格水平居中于屏幕", UiTokens.DESIGN_W / 2f,
                (PauseDialog.centerX(0) + PauseDialog.centerX(2)) / 2f, 0.5f);
        float rowStep1 = PauseDialog.centerY(3) - PauseDialog.centerY(0);
        float rowStep2 = PauseDialog.centerY(6) - PauseDialog.centerY(3);
        assertEquals("九宫格三行等距", rowStep1, rowStep2, 0.01f);
        assertEquals(6, PauseDialog.cellAt(2, 0));
        assertEquals(-1, PauseDialog.cellAt(0, 2));
    }
}
