package tv.wanban.arcade;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallConsistencyCheck;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesRom;
import tv.wanban.service.web.WebGameModule;

/**
 * Regression guard for the hall-card mismatch: a card used to take its title and
 * glyph from a positional array while the launch id came from a separately
 * ordered list, so re-ordering the hall showed one game and started another.
 *
 * <p>Every test here asserts the single data path slot → game id → GameMetadata.
 * v0.5.0: 持久化身份改为字符串 id，位置 slot 只是进程内下标，不再有数字号段。
 */
public class HallConsistencyTest {

    /** 内置网页应用：id、name、icon。与 HallConsistencyCheck.EXPECTED_WEB 同源。 */
    private static final String[][] BUILT_IN_WEB = {
            {WebGameModule.DINO_ID, "小恐龙", "恐"},
            {WebGameModule.GAMES_ON_TV_ID, "GamesOnTV", "视"},
            {WebGameModule.SURF_ID, "Surf", "浪"},
            {WebGameModule.KUAISHOU_ID, "快手", "快"},
    };

    @Test public void everySlotPaintsTheGameItLaunches() {
        /* v0.4.0.3：EXPECTED_ROWS 是内置行数下限（5，5 款内嵌网页应用）。
           在线 FC 与小应用由各自清单在运行时注册，所以这里按"不少于下限"断言。 */
        assertTrue("注册行数不能少于下限",
                GameCatalog.slots() >= HallConsistencyCheck.EXPECTED_ROWS);
        Set<String> ids = new HashSet<>();
        for (int slot = 0; slot < GameCatalog.slots(); slot++) {
            GameMetadata meta = GameCatalog.metaOfSlot(slot);
            assertNotNull("slot " + slot + " has metadata", meta);
            assertEquals("slot " + slot + " id", meta.id, GameCatalog.gameOfSlot(slot));
            assertSame("slot " + slot + " reads the same record", meta, GameCatalog.meta(meta.id));
            assertEquals("slot " + slot + " title", meta.name, GameCatalog.titleOfSlot(slot));
            assertEquals("slot " + slot + " glyph", meta.icon, GameCatalog.iconOfSlot(slot));
            assertEquals("slot " + slot + " devices", meta.devices, GameCatalog.devicesOfSlot(slot));
            assertTrue("slot " + slot + " is unique", ids.add(meta.id));
            assertEquals("slot " + slot + " reverse lookup", slot, GameCatalog.slotOfGame(meta.id));
        }
    }

    @Test public void noParallelCardArraysRemain() {
        for (String banned : new String[]{"TITLES", "ICONS"}) {
            try {
                GameCatalog.class.getDeclaredField(banned);
                fail("GameCatalog must not keep the positional array " + banned);
            } catch (NoSuchFieldException expected) {
                /* this is the point of the fix */
            }
        }
    }

    @Test public void builtInWebGamesMatchTheirIdNameAndModule() {
        for (String[] expected : BUILT_IN_WEB) {
            String id = expected[0];
            GameMetadata meta = GameCatalog.meta(id);
            assertNotNull("game " + id + " registered", meta);
            assertEquals("game " + id + " name", expected[1], meta.name);
            assertEquals("game " + id + " glyph", expected[2], meta.icon);
            assertEquals("game " + id + " kind", GameMetadata.KIND_WEB, meta.kind);
            assertNotEquals("built-in web game " + id + " must not boot the emulator",
                    NesGameModule.class, meta.module);
            assertTrue("game " + id + " listed in the hall", GameCatalog.slotOfGame(id) >= 0);
        }
    }

    @Test public void everyHallIdIsAStringAndUnique() {
        List<GameMetadata> all = GameRegistry.get().all();
        Set<String> seen = new HashSet<>();
        for (GameMetadata meta : all) {
            assertNotNull("registry entry has an id", meta.id);
            assertFalse("registry id must not be blank", meta.id.trim().isEmpty());
            assertFalse("registry id must not contain whitespace or commas: " + meta.id,
                    meta.id.matches(".*[,\\s].*"));
            assertTrue("duplicate registry id " + meta.id, seen.add(meta.id));
        }
        assertTrue("expected at least the built-in web games, got " + Arrays.toString(seen.toArray()),
                seen.containsAll(Arrays.asList(
                        WebGameModule.DINO_ID, WebGameModule.GAMES_ON_TV_ID,
                        WebGameModule.SURF_ID, WebGameModule.KUAISHOU_ID)));
        assertNull(GameRegistry.get().find(WebGameModule.RHYTHM_TV_ID));
        assertFalse(WebGameModule.isWeb(WebGameModule.RHYTHM_TV_ID));
    }

    @Test public void mazeChaseIsRetiredFromHost() {
        /* v0.4.0.5: 迷宫追逐移出宿主，改由 wanban-apps 渠道 DEX 小应用（tv.wanban.maze）分发。
           宿主不再预注册它——元数据只会在 AppLibrary 读 index.json 时按需注册。 */
        assertNull(GameCatalog.meta("tv.wanban.maze"));
        assertTrue(GameCatalog.slotOfGame("tv.wanban.maze") < 0);
        for (GameMetadata meta : GameRegistry.get().all()) {
            assertNotEquals("host must not pre-register the maze mini-app",
                    "tv.wanban.maze", meta.id);
        }
    }

    @Test public void builtInEmulatorTitlesAreRetired() {
        /* v0.4.0.3: 内置 FC 下线，清单为空，市场里也不再预置这两条。 */
        assertEquals(0, NesRom.ALL.length);
        assertNull(NesRom.byId("battle_city"));
        assertNull(NesRom.byId("bomberman"));
        assertNull(GameCatalog.meta("battle_city"));
        assertNull(GameCatalog.meta("bomberman"));
        assertTrue(GameCatalog.slotOfGame("battle_city") < 0);
        assertTrue(GameCatalog.slotOfGame("bomberman") < 0);
        for (GameMetadata meta : GameRegistry.get().all()) {
            assertNotEquals("no built-in rom may still be registered", "battle_city", meta.id);
            assertNotEquals("no built-in rom may still be registered", "bomberman", meta.id);
        }
    }

    @Test public void startupSelfCheckIsClean() {
        List<String> problems = HallConsistencyCheck.problems();
        assertTrue("unexpected hall problems: " + problems, problems.isEmpty());
        HallConsistencyCheck.verifyOrThrow();
        assertEquals("", HallConsistencyCheck.summary());
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
