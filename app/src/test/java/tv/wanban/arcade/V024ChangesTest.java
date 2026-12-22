package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.core.input.KeyDiagnostics;
import tv.wanban.service.nes.NesHeader;
import tv.wanban.service.rom.RomEntry;
import tv.wanban.service.rom.RomStore;

/**
 * v0.2.4: the feedback asked for four things, and three of them are pure data —
 * the iNES header on the card, the four card states, and the white-list URL.
 * They are pinned here so a later refactor cannot quietly start claiming a
 * capability the ROM file does not declare.
 */
public class V024ChangesTest {

    /** 16-byte iNES header: "NES\u001a", prg banks, chr banks, flags6, flags7. */
    private static byte[] header(int prg, int chr, int flags6, int flags7) {
        byte[] head = new byte[16];
        head[0] = 'N';
        head[1] = 'E';
        head[2] = 'S';
        head[3] = 0x1a;
        head[4] = (byte) prg;
        head[5] = (byte) chr;
        head[6] = (byte) flags6;
        head[7] = (byte) flags7;
        return head;
    }

    @Test
    public void headerSuppliesBatteryMapperAndSpec() {
        /* flags6 0x02 = battery-backed save; mapper 0 in both nibbles */
        NesHeader head = NesHeader.parse(header(2, 1, 0x02, 0x00), 16, 40976L);
        assertTrue(head.valid);
        assertTrue(head.playable());
        assertTrue(head.battery);
        assertFalse(head.trainer);
        assertFalse(head.nes2);
        assertEquals(0, head.mapper);
        assertEquals(32, head.prgKb);
        assertEquals(8, head.chrKb);
        assertEquals("32K PRG \u00b7 8K CHR \u00b7 M0", head.spec());
        assertEquals("\u5b58\u6863", head.saveText());
        assertEquals("", head.marker());
    }

    @Test
    public void headerReadsMapperFourBitsFromBothBytes() {
        /* flags6 high nibble 0x3 + flags7 high nibble 0x20 -> mapper 0x23 */
        NesHeader head = NesHeader.parse(header(8, 0, 0x30, 0x20), 16, 131088L);
        assertEquals(0x23, head.mapper);
        assertEquals(128, head.prgKb);
        assertEquals(0, head.chrKb);
        assertEquals("128K PRG \u00b7 CHR RAM \u00b7 M35", head.spec());
        assertFalse(head.battery);
        assertEquals("\u65e0\u5b58\u6863", head.saveText());
    }

    @Test
    public void nes20FlagIsReportedOnTheCard() {
        NesHeader head = NesHeader.parse(header(2, 1, 0x00, 0x08), 16, 40976L);
        assertTrue(head.nes2);
        assertTrue(head.spec().contains("NES2.0"));
    }

    @Test
    public void truncatedFileIsNotCalledAHeader() {
        NesHeader head = NesHeader.parse(new byte[] {'N', 'E', 'S'}, 3, 3L);
        assertFalse(head.valid);
        assertFalse(head.playable());
        assertEquals("\u975e\u6807\u51c6\u5934", head.marker());
        assertEquals("\u5934\u90e8\u672a\u8bc6\u522b", head.spec());
        assertEquals("\u5b58\u6863\u672a\u77e5", head.saveText());

        NesHeader wrongMagic = NesHeader.parse(new byte[16], 16, 40976L);
        assertFalse(wrongMagic.valid);
        assertEquals("\u975e\u6807\u51c6\u5934", wrongMagic.marker());
    }

    @Test
    public void fileShorterThanItsHeaderClaimsIsASizeFault() {
        /* claims 8 x 16K PRG = 128K but only 20000 bytes on disk: not launchable */
        NesHeader head = NesHeader.parse(header(8, 0, 0x00, 0x00), 16, 20000L);
        assertTrue(head.valid);
        assertTrue(head.sizeFault);
        assertFalse(head.playable());
        assertEquals("\u89c4\u683c\u5f02\u5e38", head.marker());
    }

    @Test
    public void farOversizedFileIsMarkedAsMulticart() {
        /* expected 40976; a 100K tail means several games were glued into one file */
        NesHeader head = NesHeader.parse(header(2, 1, 0x00, 0x00), 16, 40976L + 65536L + 1000L);
        assertTrue(head.valid);
        assertTrue(head.multicart);
        assertEquals("\u5408\u5361", head.marker());
        assertTrue(head.playable());
    }

    @Test
    public void cardSecondLineCoversAllFourStates() {
        RomEntry entry = new RomEntry("contra", "\u9b42\u6597\u7f57", "\u9b42\u6597\u7f57.nes",
                131088L, "ACT", 1988);

        String missing = HallCardText.online(entry, HallCardText.ST_MISSING, 0, null);
        assertTrue(missing.contains("\u672a\u4e0b\u8f7d"));
        assertTrue(missing.contains("OK \u4e0b\u8f7d"));

        String running = HallCardText.online(entry, HallCardText.ST_DOWNLOADING, 42, null);
        assertEquals("\u4e0b\u8f7d\u4e2d 42% \u00b7 \u8fd4\u56de\u952e\u53d6\u6d88", running);

        /* the percent is clamped so a stuck transfer can never print 100% */
        assertTrue(HallCardText.online(entry, HallCardText.ST_DOWNLOADING, 140, null)
                .contains("99%"));

        String ready = HallCardText.online(entry, HallCardText.ST_READY, 100, null);
        assertTrue(ready.contains("ACT \u00b7 1988"));
        assertTrue(ready.contains("128K"));
        assertTrue(ready.contains("\u5934\u90e8\u672a\u8bc6\u522b"));

        String failed = HallCardText.online(entry, HallCardText.ST_FAILED, 0, "\u8d85\u65f6");
        assertTrue(failed.startsWith("\u8d85\u65f6"));
        assertTrue(failed.contains("OK \u91cd\u8bd5"));
    }

    @Test
    public void builtInCardStillPrintsItsOwnSize() {
        NesHeader head = NesHeader.parse(header(2, 1, 0x00, 0x00), 16, 24592L);
        String text = HallCardText.builtIn("\u5766\u514b\u5927\u6218\u00b7FC", 24592L, head);
        assertTrue(text.startsWith("\u5185\u7f6e"));
        assertTrue(text.contains("24K"));
        assertTrue(text.contains("\u65e0\u5b58\u6863"));
    }

    @Test
    public void whiteListUrlSwitchesBetweenProxyAndRawAndEncodesChinese() {
        RomEntry entry = new RomEntry("contra", "\u9b42\u6597\u7f57", "\u9b42\u6597\u7f57.nes",
                131088L, "ACT", 1988);
        String repo = "https://raw.githubusercontent.com/qizhuocai/FCEmulator_Qizhuo/1.0.0/";
        String proxy = "https://gh-proxy.org/";

        String direct = entry.url(repo, "ROM/CN/", proxy, false);
        assertEquals("https://raw.githubusercontent.com/qizhuocai/FCEmulator_Qizhuo/1.0.0/ROM/CN/"
                + "%E9%AD%82%E6%96%97%E7%BD%97.nes", direct);

        String accelerated = entry.url(repo, "ROM/CN/", proxy, true);
        assertEquals("https://gh-proxy.org/" + direct, accelerated);

        /* no proxy configured at all must still yield a usable direct URL */
        assertEquals(direct, entry.url(repo, "ROM/CN/", "", true));
    }

    @Test
    public void storedFileNameCannotEscapeTheRomFolder() {
        assertEquals("contra.nes", RomStore.safeName("ROM/CN/contra.nes"));
        assertEquals("contra.nes", RomStore.safeName("C:\\roms\\contra.nes"));
        assertEquals("a_b_c.nes", RomStore.safeName("a:b*c.nes"));
        assertEquals("rom.nes", RomStore.safeName("   "));
        assertTrue(RomStore.safeName(".hidden.nes").startsWith("rom"));
    }

    @Test
    public void keyDiagnosticsKnowsEveryMenuAliasFromTheFeedback() {
        /* the 0.2.3 report said the Huawei remote's menu key was still unread, so all
           spellings of "menu" must map to the same pad bit */
        int[] aliases = {
                82,   /* KEYCODE_MENU */
                176,  /* KEYCODE_SETTINGS */
                256,  /* KEYCODE_TV_CONTENTS_MENU */
                257,  /* KEYCODE_TV_MEDIA_CONTEXT_MENU */
                110,  /* KEYCODE_BUTTON_MODE */
        };
        for (int keyCode : aliases) {
            assertTrue("keyCode " + keyCode + " should be a menu alias",
                    KeyDiagnostics.isMenuAlias(keyCode));
            assertTrue("keyCode " + keyCode + " should have a readable name",
                    KeyDiagnostics.name(keyCode).length() > 0);
        }
        assertFalse(KeyDiagnostics.isMenuAlias(4));
        /* 108 is a real START button, not a "menu" spelling: the pad treats it as START
           but the Activity fallback must not swallow it as a menu key. */
        assertFalse(KeyDiagnostics.isMenuAlias(108));
        assertEquals("BUTTON_START", KeyDiagnostics.name(108));
    }
}
