package tv.wanban.core.hall;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class MarketCategoriesTest {
    private static MarketLayout.Entry entry(String id, String source, String category, boolean app) {
        return new MarketLayout.Entry(id, source, category, app);
    }

    @Test public void allSourcesMixFcAndNativeGamesWithinEachCategory() {
        MarketLayout.Plan plan = MarketLayout.buildAll(Arrays.asList(
                entry("native.strategy", "apps", "strategy", false),
                entry("native.action", "apps", "action", false),
                entry("native.tool", "apps", "tool", true),
                entry("native.unknown", "apps", "", false),
                entry("fc.action", "fc", "ACT", false),
                entry("fc.strategy", "fc", "strategy", false),
                entry("fc.unknown", "fc", "new-category", false)));
        assertEquals("应用:1,动作:2,策略:2,未分类:2", MarketLayout.describe(plan));
        assertArrayEquals(new String[]{"native.tool", "native.action", "fc.action",
                "native.strategy", "fc.strategy", "native.unknown", "fc.unknown"}, plan.ids);
    }

    @Test public void selectingFcKeepsCategoriesAndUnknownGamesAtTheEnd() {
        MarketLayout.Plan plan = MarketLayout.buildSingle(Arrays.asList(
                entry("fc.unknown", "fc", "", false),
                entry("fc.puzzle", "fc", "puzzle", false),
                entry("fc.action", "fc", "action", false)), "FC 游戏 · 精选", null, 0);
        assertEquals("动作:1,益智:1,未分类:1", MarketLayout.describe(plan));
        assertEquals("fc.unknown", plan.ids[2]);
    }

    @Test public void firstAndLaterMarketHeadingsHaveSpaceAndCardsRemainReachable() {
        for (int[] size : new int[][]{{1920,1080},{1280,720},{844,390},{800,360}}) {
            boolean tv = size[0] > 1000;
            HostLayout grid = new HostLayout(size[0],size[1],1,0,0,0,0,tv,1.2f,true);
            HallModel hall = new HallModel("");
            hall.setMarketLayout(grid); hall.setTab(HallModel.TAB_MARKET);
            hall.setMarketSections(new String[]{"a","b","c"},
                    new String[]{"策略","益智","未分类"},new int[]{1,1,1},false);
            assertTrue(hall.section(0).titleY >= grid.live.y + grid.live.h + (tv ? 80 : 16));
            for (HallModel.Section section : hall.sections()) {
                assertEquals(grid.head,section.rowTop-section.titleY,.01f);
                float scroll = grid.reveal(0,hall.cardY(section.start),hall.contentHeight());
                float x = hall.cardX(section.start)+grid.icon/2;
                float y = hall.cardY(section.start)+grid.icon/2-scroll;
                assertEquals(section.start,hall.cardAt(x,y,scroll));
                assertEquals(-1,hall.cardAt(x,section.titleY+10-scroll,scroll));
            }
            HallModel.Section first=hall.section(0), next=hall.section(1);
            assertTrue(next.titleY >= first.rowTop+grid.cardHeight+(tv?60:16));
        }
    }
}
