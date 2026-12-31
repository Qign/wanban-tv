package tv.wanban.core.search;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class SearchDiscoveryTest {
    @Test public void commonNamespaceCannotMatchEveryApp() {
        for (String word : Arrays.asList("tv", "wanban", "an")) {
            assertFalse(word, SearchModel.matches("贪吃蛇", "tv.wanban.snake", word));
            assertFalse(word, SearchModel.matches("数字拼图", "tv.wanban.puzzle", word));
        }
        assertTrue(SearchModel.matches("贪吃蛇", "tv.wanban.snake", "snake"));
        assertTrue(SearchModel.matches("贪吃蛇", "tv.wanban.snake", "tv.wanban.snake"));
    }
    @Test public void exactNameOutranksInitialsAndPackageSuffix() {
        List<String> names = new ArrayList<>(Arrays.asList("别的内容", "坦克大战", "TKDZ"));
        names.sort((a, b) -> Integer.compare(SearchModel.score(a, "tv.wanban.tkdz", "tkdz"),
                SearchModel.score(b, "tv.wanban.tkdz", "tkdz")));
        assertEquals(Arrays.asList("TKDZ", "坦克大战", "别的内容"), names);
    }
    @Test public void chineseInitialsAndMixedTokensStillWork() {
        assertTrue(SearchModel.matches("坦克大战", "fc.battle-city", "TK DZ"));
        assertTrue(SearchModel.matches("坦克大战", "fc.battle-city", "坦克 city"));
        assertFalse(SearchModel.matches("坦克大战", "fc.battle-city", "坦克 snake"));
        assertFalse(SearchModel.matches(null, null, null));
    }
    @Test public void sectionsResetTheirColumnsWhenInstalledCountIsNotSix() {
        SearchResults layout = new SearchResults(7, 15);
        assertEquals(0, layout.column(7));
        assertEquals(layout.x(0), layout.x(7), 0.001f);
        assertTrue(layout.titleY(true) > layout.y(6));
        assertTrue(layout.y(7) > layout.titleY(true));
    }
    @Test public void directionalNavigationReachesEveryRowAndClampsShortRows() {
        SearchResults layout = new SearchResults(8, 20);
        assertEquals(7, layout.move(5, 0, 1));
        assertEquals(9, layout.move(7, 0, 1));
        assertEquals(7, layout.move(13, 0, -1));
        assertEquals(8, layout.move(8, -1, 0));
        assertEquals(13, layout.move(13, 1, 0));
        int index = 0;
        for (int i = 0; i < 8; i++) index = layout.move(index, 0, 1);
        assertEquals(26, index);
        assertEquals(27, layout.move(index, 1, 0));
    }
    @Test public void largeCatalogLastResultCanBeRevealedAndClicked() {
        SearchResults layout = new SearchResults(19, 856);
        int last = layout.size() - 1;
        float scroll = layout.reveal(last, 0f);
        assertTrue(scroll > 0f);
        assertTrue(layout.y(last) - scroll >= SearchResults.VIEW_TOP);
        assertTrue(layout.y(last) - scroll + tv.wanban.core.hall.GameCatalog.CARD_H <= SearchResults.VIEW_BOTTOM);
        assertEquals(last, layout.hit(layout.x(last) + 5, layout.y(last) - scroll + 5, scroll));
        assertEquals(-1, layout.hit(layout.x(last) + 5, SearchResults.VIEW_TOP - 1, scroll));
        assertEquals(0f, layout.reveal(0, scroll), 0.001f);
    }
    @Test public void marketOnlyAndEmptyCatalogHaveSafeGeometry() {
        SearchResults market = new SearchResults(0, 13);
        assertEquals(6, market.move(0, 0, 1));
        assertEquals(12, market.move(11, 0, 1));
        assertEquals(0, market.move(0, 0, -1));
        assertTrue(market.scrollLimit() > 0f);
        SearchResults empty = new SearchResults(0, 0);
        assertEquals(0, empty.move(15, 0, 1));
        assertEquals(0f, empty.reveal(0, 100), 0.001f);
        assertEquals(-1, empty.hit(100, 300, 0));
    }
}
