package tv.wanban.core.hall;

import org.junit.Test;
import static org.junit.Assert.*;

public class HallDiscoveryTest {
    private static final class Host implements HallFocusModel.Host {
        int activated, cards;
        boolean hit;
        @Override public int tabAt(float x, float y) { return -1; }
        @Override public boolean searchAt(float x, float y) { return false; }
        @Override public boolean musicAt(float x, float y) { return false; }
        @Override public void activateMusic() { }
        @Override public boolean sourceButtonAt(float x, float y) { return false; }
        @Override public void activateSourceButton() { }
        @Override public int sourceTabAt(float x, float y) { return -1; }
        @Override public int sourceTabCount() { return 0; }
        @Override public int cardAt(float x, float y) { return -1; }
        @Override public void activateTab(int tab) { }
        @Override public void activateSearch() { }
        @Override public void activateCard(int card) { cards++; }
        @Override public boolean scrollBy(float dy) { return false; }
        @Override public void changed() { }
        @Override public boolean discoveryEnabled() { return true; }
        @Override public boolean discoveryAt(float x, float y) { return hit; }
        @Override public void activateDiscovery() { activated++; }
    }
    @Test public void recentRowIsBoundedToAvailableIdsAndKeepsFavoritesIndependent() {
        HallModel hall = new HallModel("fav");
        hall.setMineIds(new String[]{"fav", "other", "third"});
        hall.setRecentIds(new String[]{"missing", "other", "other", "fav"});
        assertArrayEquals(new String[]{"other", "fav", "fav", "other", "third"}, hall.mineIds());
        assertEquals(3, hall.sections().size());
        assertEquals("最近游玩", hall.section(0).title);
        assertEquals(2, hall.section(0).count);
        assertEquals(HallModel.SECTION_RECENT, hall.sectionOf(0));
        assertEquals(HallModel.SECTION_FAVORITE, hall.sectionOf(2));
        assertEquals(HallModel.SECTION_ALL, hall.sectionOf(3));
        assertEquals(2, hall.sectionStart(HallModel.SECTION_FAVORITE));
        assertEquals(3, hall.sectionStart(HallModel.SECTION_ALL));
        assertEquals(2, hall.sectionCount(HallModel.SECTION_ALL));
        assertEquals("收藏", hall.section(1).title);
        assertEquals("fav", hall.persist());
        hall.setCardIndex(0); hall.moveDown();
        assertEquals(2, hall.cardIndex());
        hall.moveDown(); assertEquals(3, hall.cardIndex());
        hall.moveUp(); assertEquals(2, hall.cardIndex());
    }
    @Test public void managementContainsEachInstalledItemOnceAndCanReturnToRecentRow() {
        HallModel hall = new HallModel("fav");
        hall.setMineIds(new String[]{"fav", "other"}); hall.setRecentIds(new String[]{"other"});
        hall.setManaging(true);
        assertArrayEquals(new String[]{"fav", "other"}, hall.mineIds());
        assertEquals(1, hall.sections().size()); assertEquals("已安装", hall.section(0).title);
        hall.setManaging(false);
        assertEquals("最近游玩", hall.section(0).title);
        hall.setMineIds(new String[]{"fav"});
        assertEquals(1, hall.mineIds().length);
        assertEquals("收藏", hall.section(0).title);
    }
    @Test public void discoveryButtonCanBeReachedFromHeaderAndActivatedWithoutLaunchingACard() {
        HallModel hall = new HallModel(""); hall.setMineIds(new String[]{"one"});
        Host host = new Host(); HallFocusModel focus = new HallFocusModel(hall, host);
        hall.setLiveButtonFocused(true);
        assertTrue(focus.move(-1, 0)); assertTrue(focus.discoveryFocused());
        assertTrue(focus.activate(focus.focus())); assertEquals(1, host.activated); assertEquals(0, host.cards);
        assertTrue(focus.move(0, 1)); assertFalse(focus.discoveryFocused()); assertEquals(0, hall.cardIndex());
        host.hit = true; focus.focus(focus.hit(0, 0));
        assertTrue(focus.discoveryFocused());
        assertTrue(focus.move(0, -1)); assertTrue(hall.tabFocused());
    }
    @Test public void filteringToEmptyStillLeavesNavigationAndSettingsReachable() {
        HallModel hall = new HallModel(""); hall.setMineIds(new String[0]);
        Host host = new Host(); HallFocusModel focus = new HallFocusModel(hall, host);
        assertTrue(focus.move(0, -1));
        assertTrue(hall.tabFocused() || hall.liveButtonFocused());
        hall.setLiveButtonFocused(true); focus.move(-1, 0);
        assertTrue(focus.discoveryFocused());
        focus.move(0, 1);
        assertTrue(hall.liveButtonFocused() || focus.discoveryFocused());
    }
    @Test public void modalConsumesOnlyItsOwnOptionsAndNeverActivatesOnHover() {
        final int[] calls = {0};
        DiscoveryPanel panel = new DiscoveryPanel(new DiscoveryPanel.Host() {
            @Override public void choose(int item) { calls[0]++; }
            @Override public void dismiss() { }
            @Override public void changed() { }
        });
        panel.open(DiscoveryFilter.REMOTE, false, 20, 3, "当前：遥控器");
        int hit = panel.hit(600 * tv.wanban.core.ui.UiTokens.BOARD_TO_DESIGN, 230 * tv.wanban.core.ui.UiTokens.BOARD_TO_DESIGN);
        assertEquals(0, hit); panel.focus(hit); assertEquals(0, calls[0]);
        assertTrue(panel.activate(hit)); assertEquals(1, calls[0]);
        assertEquals(-1, panel.hit(10, 10));
        panel.close(); assertFalse(panel.activate(0));
    }
}
