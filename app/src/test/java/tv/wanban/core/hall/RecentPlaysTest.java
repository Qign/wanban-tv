package tv.wanban.core.hall;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class RecentPlaysTest {
    @Test public void repeatedLaunchMovesToFrontAndPersistsUsage() {
        RecentPlays plays = new RecentPlays();
        plays.record("tv.wanban.a", 100); plays.record("tv.wanban.b", 200); plays.record("tv.wanban.a", 300);
        RecentPlays restored = RecentPlays.fromStored(plays.persist());
        assertArrayEquals(new String[]{"tv.wanban.a", "tv.wanban.b"}, restored.visible(Arrays.asList("tv.wanban.a", "tv.wanban.b")));
        assertEquals(300, restored.find("tv.wanban.a").lastPlayed);
        assertEquals(2, restored.find("tv.wanban.a").launches);
    }
    @Test public void staleEntriesNeverDisplaceAvailableRecentItems() {
        RecentPlays plays = new RecentPlays();
        for (int i = 0; i < 12; i++) plays.record("game" + i, i);
        assertArrayEquals(new String[]{"game6", "game5", "game4", "game3", "game2", "game1"},
                plays.visible(Arrays.asList("game0", "game1", "game2", "game3", "game4", "game5", "game6")));
    }
    @Test public void historyIsBoundedAndRemovalSurvivesRestart() {
        RecentPlays plays = new RecentPlays();
        for (int i = 0; i <= RecentPlays.MAX_ENTRIES; i++) plays.record("game" + i, i);
        assertNull(plays.find("game0"));
        plays.remove("game40");
        assertNull(RecentPlays.fromStored(plays.persist()).find("game40"));
    }
    @Test public void corruptStorageIsSkippedWithoutLosingGoodRows() {
        RecentPlays plays = RecentPlays.fromStored("bad|x|1;good|123|4;good|456|2;no|1|0;other|-2|1;bad id|1|1;ok|99|2");
        assertEquals(4, plays.find("good").launches);
        assertNotNull(plays.find("ok"));
        assertNull(plays.find("bad")); assertNull(plays.find("other")); assertNull(plays.find("bad id"));
    }
    @Test public void invalidIdsCannotBreakTheStorageFormatAndCountersSaturate() {
        RecentPlays plays = RecentPlays.fromStored("valid|1|9223372036854775807");
        plays.record("valid", 2); plays.record("bad|id", 4); plays.record("bad;id", 4);
        assertEquals(Long.MAX_VALUE, plays.find("valid").launches);
        assertArrayEquals(new String[]{"valid"}, plays.visible(Arrays.asList("valid", "bad|id", "bad;id")));
    }
}
