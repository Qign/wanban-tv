package tv.wanban.arcade;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallConsistencyCheck;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesRom;

/**
 * Regression guard for the hall-card mismatch: a card used to take its title and
 * glyph from a positional array while the launch id came from a separately
 * ordered list, so re-ordering the hall showed one game and started another.
 *
 * <p>Every test here asserts the single data path slot → game id → GameMetadata.
 */
public class HallConsistencyTest {

    @Test public void everySlotPaintsTheGameItLaunches() {
        /* v0.4.0.3：EXPECTED_COUNT 是 id 上界（22 = 节奏接物），EXPECTED_ROWS 是行数下限（17，内置 FC 下线后）。
           下限不是精确值——新增游戏只抬高上界，所以这里按"不少于下限"断言，
           精确行数由 V0254ChangesTest#hallLostExactlyOneSlot 钉住。 */
        assertTrue("注册行数不能少于下限",
                GameCatalog.slots() >= HallConsistencyCheck.EXPECTED_ROWS);
        java.util.Set<Integer> ids = new java.util.HashSet<>();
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

    @Test public void thirteenLegacyTitlesMatchTheirIdNameAndModule() {
        for (int id = 1; id <= HallConsistencyCheck.EXPECTED_NAMES.length; id++) {
            if (HallConsistencyCheck.isRetiredId(id)) {
                assertNull("retired game " + id + " must not be registered", GameCatalog.meta(id));
                continue;
            }
            GameMetadata meta = GameCatalog.meta(id);
            assertNotNull("game " + id + " registered", meta);
            assertEquals("game " + id + " name", HallConsistencyCheck.EXPECTED_NAMES[id - 1], meta.name);
            assertEquals("game " + id + " glyph", HallConsistencyCheck.EXPECTED_ICONS[id - 1], meta.icon);
            assertEquals("game " + id + " module",
                    HallConsistencyCheck.EXPECTED_MODULES[id - 1], meta.module);
            assertNotEquals("legacy game " + id + " must not boot the emulator",
                    NesGameModule.class, meta.module);
            assertTrue("game " + id + " listed in the hall", GameCatalog.slotOfGame(id) >= 0);
        }
    }

    @Test public void mazeChaseIsRetiredFromHost() {
        /* v0.4.0.5: 迷宫追逐移出宿主，改由 wanban-apps 渠道 DEX 小应用（tv.wanban.maze）分发；10 号永不复用。 */
        assertNull(GameCatalog.meta(10));
        assertTrue(GameCatalog.slotOfGame(10) < 0);
        for (GameMetadata meta : GameRegistry.get().all()) assertNotEquals(10, meta.id);
        assertTrue(HallConsistencyCheck.isRetiredId(10));
    }

    @Test public void builtInEmulatorTitlesAreRetired() {
        /* v0.4.0.3: 内置 FC 下线，清单与 id 区间同时为空，市场里也不再预置这两条。 */
        assertEquals(0, NesRom.ALL.length);
        assertEquals(13, NesRom.LAST_ID);
        assertNull(NesRom.byId(14));
        assertNull(NesRom.byId(15));
        assertNull(GameCatalog.meta(14));
        assertNull(GameCatalog.meta(15));
        assertTrue(GameCatalog.slotOfGame(14) < 0);
        assertTrue(GameCatalog.slotOfGame(15) < 0);
        for (GameMetadata meta : GameRegistry.get().all()) {
            assertNotEquals("no built-in rom may still be registered", 14, meta.id);
            assertNotEquals("no built-in rom may still be registered", 15, meta.id);
        }
    }
    @Test public void startupSelfCheckIsClean() {
        List<String> problems = HallConsistencyCheck.problems();
        assertTrue("unexpected hall problems: " + problems, problems.isEmpty());
        HallConsistencyCheck.verifyOrThrow();
        assertEquals("", HallConsistencyCheck.summary());
    }
}
