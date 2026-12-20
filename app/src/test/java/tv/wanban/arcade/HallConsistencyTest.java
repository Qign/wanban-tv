package tv.wanban.arcade;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Regression guard for the hall-card mismatch: a card used to take its title and
 * glyph from a positional array while the launch id came from a separately
 * ordered list, so re-ordering the hall showed one game and started another.
 *
 * <p>Every test here asserts the single data path slot → game id → GameMetadata.
 */
public class HallConsistencyTest {

    @Test public void everySlotPaintsTheGameItLaunches() {
        /* v0.4.0：EXPECTED_COUNT 是 id 上界（18 = Surf），实际注册行数用 EXPECTED_ROWS（17，
           17 作废、19/20 下线），大厅槽位数与注册行数一一对应。 */
        assertEquals(HallConsistencyCheck.EXPECTED_ROWS, GameCatalog.slots());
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

    @Test public void twoEmulatorTitlesMatchTheirIdNameAndRomAsset() {
        assertEquals(2, NesRom.ALL.length);
        assertEquals(NesRom.FIRST_ID, NesRom.ALL[0].id);
        assertEquals(NesRom.FIRST_ID + 1, NesRom.ALL[1].id);
        assertEquals(14, NesRom.FIRST_ID);
        assertEquals(15, NesRom.LAST_ID);
        assertEquals("坦克大战·FC", NesRom.ALL[0].name);
        assertEquals("炸弹人·FC", NesRom.ALL[1].name);
        assertEquals("roms/battle_city.nes", NesRom.ALL[0].assetPath());
        assertEquals("roms/bomberman.nes", NesRom.ALL[1].assetPath());
        assertNull(NesRom.byId(13));

        for (NesRom rom : NesRom.ALL) {
            GameMetadata meta = GameCatalog.meta(rom.id);
            assertNotNull("rom id " + rom.id + " registered", meta);
            assertEquals("rom " + rom.asset + " name", rom.name, meta.name);
            assertEquals("rom " + rom.asset + " glyph", rom.icon, meta.icon);
            assertEquals("rom " + rom.asset + " dispatches to the emulator",
                    NesGameModule.class, meta.module);
            int slot = GameCatalog.slotOfGame(rom.id);
            assertTrue("rom " + rom.asset + " has a card", slot >= 0);
            assertEquals("rom " + rom.asset + " card title", rom.name, GameCatalog.titleOfSlot(slot));
            assertEquals("rom " + rom.asset + " card glyph", rom.icon, GameCatalog.iconOfSlot(slot));
            assertTrue("rom " + rom.asset + " reachable on phone",
                    (GameCatalog.devicesOfSlot(slot) & GameCatalog.REMOTE) != 0);
        }
    }

    @Test public void emulatorCardsComeFirstInTheHall() {
        assertEquals(14, GameCatalog.gameOfSlot(0));
        assertEquals(15, GameCatalog.gameOfSlot(1));
    }

    @Test public void startupSelfCheckIsClean() {
        List<String> problems = HallConsistencyCheck.problems();
        assertTrue("unexpected hall problems: " + problems, problems.isEmpty());
        HallConsistencyCheck.verifyOrThrow();
        assertEquals("", HallConsistencyCheck.summary());
    }
}
