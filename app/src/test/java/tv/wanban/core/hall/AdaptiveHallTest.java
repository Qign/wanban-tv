package tv.wanban.core.hall;

import org.junit.Test;
import tv.wanban.core.input.InputRouter;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.input.DeviceProfile;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputEvent;

import static org.junit.Assert.*;

public class AdaptiveHallTest {
    static String[] ids(int n) {
        String[] a = new String[n];
        for (int i = 0; i < n; i++) a[i] = "id" + i;
        return a;
    }

    static class Host implements HallFocusModel.Host {
        final HallModel model;
        float offset;
        String launched;
        int calls;
        Host(HallModel model) { this.model = model; }
        public float scrollOffset() { return offset; }
        public boolean hasQueue() { return true; }
        public boolean discoveryEnabled() { return true; }
        public int tabAt(float x, float y) { return -1; }
        public boolean searchAt(float x, float y) { return false; }
        public boolean musicAt(float x, float y) { return false; }
        public boolean sourceButtonAt(float x, float y) { return false; }
        public void activateSourceButton() { }
        public void activateMusic() { }
        public int sourceTabAt(float x, float y) { return -1; }
        public int sourceTabCount() { return 0; }
        public int cardAt(float x, float y) { return model.cardAt(x, y, offset); }
        public void activateTab(int tab) { model.setTab(tab); }
        public void activateSearch() { }
        public void activateCard(int card) { calls++; launched = model.ids()[card]; }
        public boolean scrollBy(float dy) { offset += dy; return true; }
        public void changed() { }
    }

    private static HostLayout layout(boolean tv) {
        return new HostLayout(tv ? 1920 : 844, tv ? 1080 : 390, 1, 0, 0, 0, 0, tv, 1);
    }

    @Test public void boardRoundTripAndLastRowMatchDisplayedId() {
        for (int[] window : new int[][]{{1920,1080,6,240},{1280,720,6,240},
                {844,390,7,88},{812,375,7,82},{800,360,7,76}}) {
            boolean tv = window[2] == 6;
            HostLayout g = new HostLayout(window[0], window[1], 1, 0, 0, 0, 0, tv, 1);
            assertEquals(window[2], g.columns);
            assertEquals(window[3], g.icon, .01);
            for (int count : new int[]{0,1,2,6,7,8,13,14,15,37}) {
                HallModel m = new HallModel("");
                m.setLayout(g);
                m.setMineIds(ids(count));
                assertEquals(count == 0 ? 0 : 1, m.sectionCount());
                if (count == 0) continue;
                assertEquals((count + g.columns - 1) / g.columns, m.section(0).rows());
                for (int i = 0; i < count; i++) {
                    float offset = g.reveal(0, m.cardY(i), m.contentHeight());
                    float x = m.cardX(i) + g.icon / 2, y = m.cardY(i) + g.icon / 2 - offset;
                    assertTrue(m.cardY(i) + g.cardHeight - offset <= g.height);
                    int hit = m.cardAt(g.x(g.left + g.scale * x), g.y(g.top + g.scale * y), offset);
                    assertEquals(i, hit);
                    assertEquals("id" + i, m.ids()[hit]);
                    m.setCardIndex(i);
                    m.moveDown();
                    assertEquals(i / g.columns + 1 == m.section(0).rows() ? i :
                            Math.min(i + g.columns, count - 1), m.cardIndex());
                }
            }
        }
    }

    @Test public void cutoutsDensityAndHitZones() {
        for (int left : new int[]{0,96}) {
            HostLayout g = new HostLayout(2532,1170,3,left,12,96-left,48,false,1.2f);
            HallModel m = new HallModel("");
            m.setLayout(g); m.setMineIds(ids(21));
            HallFocusModel f = new HallFocusModel(m, new Host(m));
            assertEquals(-1, f.hit(g.x(left - 1), g.firstTitle));
            assertEquals(-1, f.hit(g.x(2532), 28));
            assertEquals(-1, f.hit(150, g.y(1170)));
            assertEquals(7, m.columns());
            HostLayout.Box[] buttons = {g.tabs[0],g.tabs[1],g.tabs[2],g.music,g.search,g.filter,g.live};
            for (HostLayout.Box b : buttons) {
                assertTrue(b.w >= 48 && b.h >= 48);
                assertTrue(f.hit(b.cx(), b.cy()) >= 0);
                for (HostLayout.Box other : buttons) if (b != other)
                    assertTrue(b.x + b.w <= other.x || other.x + other.w <= b.x ||
                            b.y + b.h <= other.y || other.y + other.h <= b.y);
            }
            assertTrue(g.filter.y + g.filter.h <= m.cardY(0));
        }
        assertTrue(new HostLayout(630,360,1,30,0,30,0,false,1).columns < 7);
    }

    @Test public void recentFavoriteAndMissingNeighborRestoreWithinGroup() {
        for (boolean tv : new boolean[]{true,false}) {
            HallModel m = new HallModel("id0,id1");
            m.setLayout(layout(tv)); m.setMineIds(ids(31)); m.setRecentIds(ids(8));
            int n = m.columns();
            assertEquals(n, m.section(0).count);
            m.setCardIndex(n - 1); m.moveDown();
            assertEquals(n + 1, m.cardIndex());
            m.moveDown();
            assertEquals("id3", m.selectedId());
            m.moveUp();
            HallModel.Position saved = m.position(3, 155);
            m.setRecentIds(new String[]{"id1","id3"});
            m.restore(saved);
            assertEquals("id1", m.selectedId());
            assertEquals(HallModel.SECTION_FAVORITE, m.sectionOf(m.cardIndex()));
            assertEquals(155, saved.scroll, 0);
            assertEquals(3, saved.filter);
            m.toggleFavorite("id1"); m.setMineIds(ids(31)); m.restore(saved);
            assertEquals("id0", m.selectedId());
            m.setMineIds(ids(0)); m.restore(saved);
            assertFalse(m.cardCount() > 0);
            assertTrue(m.offerMarket());
        }
    }

    @Test public void thirdRowPointerAndReturnDoNotJumpToRecentCopy() {
        for (boolean tv : new boolean[]{true,false}) {
            HostLayout g = layout(tv);
            HallModel m = new HallModel("");
            m.setLayout(g); m.setMineIds(ids(36));
            m.setRecentIds(new String[]{"id12","id15"});
            Host host = new Host(m);
            HallFocusModel f = new HallFocusModel(m, host);
            int index = 17;
            host.offset = g.reveal(0, m.cardY(index), m.contentHeight());
            assertTrue(host.offset > 0);
            InputRouter router = new InputRouter();
            float x = m.cardX(index) + 30, y = m.cardY(index) + 30 - host.offset;
            InputEvent down = InputEvent.pointer(InputActions.POINTER_DOWN, InputEvent.DOWN, DeviceProfile.TOUCH,x,y,0);
            InputEvent up = InputEvent.pointer(InputActions.POINTER_UP, InputEvent.UP, DeviceProfile.TOUCH,x,y,50);
            router.route(down, f); router.reset(); router.route(up, f);
            assertEquals(0, host.calls);
            router.route(down, f); router.route(up, f); router.route(up, f);
            assertEquals(1, host.calls);
            assertEquals("id15", host.launched);
            HallModel.Position pos = m.position(0,host.offset);
            m.setRecentIds(new String[]{"id15","id12"});
            m.restore(pos);
            assertEquals(index, m.cardIndex());
            assertEquals(index, m.cardAt(x,y,pos.scroll));
            m.toggleFavorite("id0");
            m.setMineIds(ids(36)); m.restore(pos);
            assertEquals("id15",m.selectedId());
            assertEquals(HallModel.SECTION_ALL, m.sectionOf(m.cardIndex()));
        }
    }

    @Test public void marketShortcutAndLegacyGridStayIndependent() {
        HallModel m = new HallModel("");
        m.setLayout(layout(false)); m.setMineIds(ids(0));
        Host host = new Host(m);
        HallFocusModel f = new HallFocusModel(m, host);
        assertTrue(f.marketFocused());
        assertTrue(f.move(0,-1)); assertTrue(m.liveButtonFocused());
        assertTrue(f.move(0,1)); assertTrue(f.marketFocused());
        f.activate(f.focus());
        assertEquals(HallModel.TAB_MARKET,m.tab());
        m.setMarketIds(ids(7));
        assertEquals(6,m.columns()); assertEquals(1,m.displayRow(6));
        m.setTab(HallModel.TAB_MINE); m.setMineIds(ids(2));
        f.move(1,0); f.move(1,0);
        assertTrue(f.marketFocused());
        f.move(-1,0);
        assertEquals("id1",m.selectedId());
        assertFalse(f.marketFocused());
    }

    @Test public void dragAndControllerTakeoverKeepAVisibleTarget() {
        for (boolean tv : new boolean[]{true,false}) {
            HostLayout g = layout(tv);
            assertFalse(g.dragged(1,2));
            assertTrue(g.dragged(20,0));
            assertTrue(g.dragged(0,-20));
            HallModel m = new HallModel("");
            m.setLayout(g); m.setMineIds(ids(39));
            m.setCardIndex(2);
            float scroll = m.cardY(2) + g.row * 2;
            int target = m.nearestVisible(scroll);
            assertEquals(2 + 2*g.columns, target);
            m.setCardIndex(target);
            assertEquals(target, m.nearestVisible(scroll));
            int end = m.nearestVisible(g.limit(m.contentHeight()));
            assertTrue(m.cardY(end) >= g.limit(m.contentHeight()));
        }
    }

    @Test public void focusTimingThemeAndLightweight() {
        assertSame(Theme.NEUTRAL, Theme.forHost(null));
        for (Theme t : Theme.ALL) assertSame(t,Theme.forHost(t.id));
        HallMotion a = new HallMotion();
        a.focus(0,"a",0);
        assertEquals(260, 240*a.scale(160,false,false), .01);
        assertEquals(254.8, 240*a.scale(160,false,true), .01);
        assertEquals(0,a.glow(180,false),0);
        assertEquals(0,a.glow(290,false),0);
        assertEquals(0,a.glow(400,false),0);
        assertEquals(Long.MAX_VALUE,a.next(180,false));
        assertEquals(Long.MAX_VALUE,a.next(400,false));
        a.focus(1,"b",401);
        assertEquals(0,a.glow(402,false),0);
        assertEquals(1,a.scale(600,true,true),0);
        assertEquals(0,a.glow(900,true),0);
        assertEquals(Long.MAX_VALUE,a.next(900,true));
    }
}
