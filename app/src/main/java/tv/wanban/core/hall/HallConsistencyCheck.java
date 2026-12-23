package tv.wanban.core.hall;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.service.nes.NesGameModule;
import tv.wanban.service.nes.NesRom;
import tv.wanban.service.web.WebGameModule;
import tv.wanban.apps.builtin.RemoteGameModule;

/**
 * Hall consistency self-check.
 *
 * <p>Guards the one thing that must never drift: for every hall slot, the name,
 * glyph and capability badges a card paints must belong to the very game id the
 * slot launches, and that id must own the right module (ROM asset for the
 * emulator titles, the legacy module for the built-in ones).
 *
 * <p>The {@code EXPECTED_*} tables below are <b>assertions only</b>. They are
 * never read to paint the hall — {@link GameCatalog#metaOfSlot(int)} is the only
 * source for card data — so a renamed or re-ordered registry entry fails loudly
 * here instead of silently mismatching on screen.
 *
 * <p>Used twice: once at startup ({@link #summary()}), once from unit tests.
 */
public final class HallConsistencyCheck {

    /** Assets are checked through this probe so the data check stays Android-free. */
    interface AssetProbe { boolean exists(String assetPath); }

    /**
     * C-01：内置行数下限 = 5 款内嵌网页应用（小恐龙 / GamesOnTV / Surf / 快手 / 节奏接物 · TV）。
     * 在线 FC 与小应用由各自清单在运行时注册，额外行数仍会被逐条检查 kind 与 module 是否匹配。
     */
    public static final int EXPECTED_ROWS = 5;

    /** 内置网页应用：id、name、icon。注册表与 WebGameModule 必须完全一致。 */
    static final String[][] EXPECTED_WEB = {
            {WebGameModule.DINO_ID, "小恐龙", "恐"},
            {WebGameModule.GAMES_ON_TV_ID, "GamesOnTV", "视"},
            {WebGameModule.SURF_ID, "Surf", "浪"},
            {WebGameModule.KUAISHOU_ID, "快手", "快"},
            {WebGameModule.RHYTHM_TV_ID, "节奏接物", "节"},
    };

    /** v0.4.0.3: 内置 FC 已下线，不再钉任何内置 ROM 行。 */
    static final String[][] EXPECTED_NES = {
    };

    private static List<String> cached;

    private HallConsistencyCheck() { }

    /** Problems found at startup; a compact banner string, empty when everything lines up. */
    public static synchronized String summary() {
        if (cached == null) cached = problems(null);
        if (cached.isEmpty()) return "";
        return "自检失败 " + cached.size() + " 项：" + cached.get(0);
    }

    /** Full problem list; empty means every slot matches its game, module and asset. */
    public static List<String> problems() { return problems(null); }

    public static List<String> problems(AssetProbe probe) {
        List<String> out = new ArrayList<>();
        checkRegistry(out);
        checkNesTable(out, probe);
        checkSlots(out);
        return out;
    }

    /** Throws when the hall would show something other than what it launches. */
    public static void verifyOrThrow() {
        List<String> out = problems(null);
        if (!out.isEmpty()) throw new IllegalStateException("hall inconsistent: " + out);
    }

    /* 1. the registry itself: ids, names, glyphs, kind and module owners */
    private static void checkRegistry(List<String> out) {
        List<GameMetadata> all = GameRegistry.get().all();
        if (all.size() < EXPECTED_ROWS)
            out.add("registry has " + all.size() + " games, expected at least " + EXPECTED_ROWS);

        Set<String> ids = new HashSet<>();
        for (GameMetadata meta : all) {
            if (meta == null) { out.add("registry contains a null entry"); continue; }
            if (meta.id == null || meta.id.isEmpty()) out.add("game with empty id registered");
            else if (!ids.add(meta.id)) out.add("duplicate game id " + meta.id);
            if (meta.name == null || meta.name.isEmpty()) out.add("game " + meta.id + " has no name");
            if (meta.icon == null || meta.icon.isEmpty()) out.add("game " + meta.id + " has no icon");
            if (meta.devices == 0) out.add("game " + meta.id + " declares no device");

            String kind = meta.kind == null ? "" : meta.kind;
            switch (kind) {
                case GameMetadata.KIND_WEB:
                    if (meta.module != RemoteGameModule.class)
                        out.add("web game " + meta.id + " module is " + meta.module + ", expected RemoteGameModule");
                    if (!WebGameModule.isWeb(meta.id))
                        out.add("web game " + meta.id + " is not handled by WebGameModule");
                    break;
                case GameMetadata.KIND_FC:
                case GameMetadata.KIND_NES:
                    if (meta.module != NesGameModule.class)
                        out.add("FC game " + meta.id + " does not dispatch to NesGameModule");
                    break;
                case GameMetadata.KIND_APP:
                    if (meta.module != null)
                        out.add("mini-app " + meta.id + " must not carry a GameModule");
                    break;
                default:
                    out.add("game " + meta.id + " has unknown kind '" + kind + "'");
            }
        }

        /* 内置网页应用：注册表条目与 WebGameModule 的地址 / 标题必须一致。 */
        for (String[] expected : EXPECTED_WEB) {
            String id = expected[0];
            GameMetadata meta = GameRegistry.get().find(id);
            if (meta == null) { out.add("web game " + id + " missing from registry"); continue; }
            if (!expected[1].equals(meta.name))
                out.add("web game " + id + " is named '" + meta.name + "', expected '" + expected[1] + "'");
            if (!expected[2].equals(meta.icon))
                out.add("web game " + id + " glyph is '" + meta.icon + "', expected '" + expected[2] + "'");
            if (meta.module != RemoteGameModule.class)
                out.add("web game " + id + " module is " + meta.module + ", expected RemoteGameModule");
            if (!WebGameModule.isWeb(id))
                out.add("web game " + id + " is not handled by WebGameModule");
            if (WebGameModule.url(id) == null || WebGameModule.url(id).isEmpty())
                out.add("web game " + id + " has no url");
            if (!WebGameModule.title(id).equals(meta.name))
                out.add("web game " + id + " card name '" + meta.name
                        + "' != WebGameModule title '" + WebGameModule.title(id) + "'");
        }
    }

    /* 2. the emulator rows: id, card text, module and ROM asset are one record */
    private static void checkNesTable(List<String> out, AssetProbe probe) {
        if (NesRom.ALL.length != EXPECTED_NES.length)
            out.add("NesRom table has " + NesRom.ALL.length + " rows, expected " + EXPECTED_NES.length);

        for (int i = 0; i < EXPECTED_NES.length; i++) {
            String[] expected = EXPECTED_NES[i];
            String expectedId = expected[0];
            if (i >= NesRom.ALL.length) { out.add("NesRom row " + i + " missing"); continue; }
            NesRom rom = NesRom.ALL[i];
            if (!rom.id.equals(expectedId))
                out.add("NesRom row " + i + " id " + rom.id + ", expected " + expectedId);
            if (!expected[1].equals(rom.name))
                out.add("NesRom row " + i + " name '" + rom.name + "', expected '" + expected[1] + "'");
            if (!expected[2].equals(rom.icon))
                out.add("NesRom row " + i + " icon '" + rom.icon + "', expected '" + expected[2] + "'");
            if (!expected[3].equals(rom.asset))
                out.add("NesRom row " + i + " asset '" + rom.asset + "', expected '" + expected[3] + "'");

            GameMetadata meta = GameCatalog.meta(rom.id);
            if (meta == null) { out.add("game id " + rom.id + " missing from registry"); continue; }
            if (!rom.name.equals(meta.name))
                out.add("game " + rom.id + " card name '" + meta.name + "' != rom name '" + rom.name + "'");
            if (!rom.icon.equals(meta.icon))
                out.add("game " + rom.id + " card icon '" + meta.icon + "' != rom icon '" + rom.icon + "'");
            if (meta.module != NesGameModule.class)
                out.add("game " + rom.id + " does not dispatch to NesGameModule");

            if (probe != null && !probe.exists(rom.assetPath()))
                out.add("ROM asset missing: " + rom.assetPath());
        }
    }

    /* 3. every hall slot paints the same game it launches */
    private static void checkSlots(List<String> out) {
        int slots = GameCatalog.slots();
        if (slots != GameRegistry.get().size())
            out.add("hall shows " + slots + " slots for " + GameRegistry.get().size() + " games");

        Set<String> seen = new HashSet<>();
        for (int slot = 0; slot < slots; slot++) {
            GameMetadata meta = GameCatalog.metaOfSlot(slot);
            if (meta == null) { out.add("slot " + slot + " has no metadata"); continue; }
            String game = GameCatalog.gameOfSlot(slot);
            if (!seen.add(game)) out.add("game " + game + " appears twice in the hall");
            if (!game.equals(meta.id))
                out.add("slot " + slot + " launches id " + game + " but shows id " + meta.id);
            if (!GameCatalog.titleOfSlot(slot).equals(meta.name))
                out.add("slot " + slot + " title does not come from game " + meta.id);
            if (!GameCatalog.iconOfSlot(slot).equals(meta.icon))
                out.add("slot " + slot + " icon does not come from game " + meta.id);
            if (GameCatalog.devicesOfSlot(slot) != meta.devices)
                out.add("slot " + slot + " devices do not come from game " + meta.id);
            if (GameCatalog.slotOfGame(game) != slot)
                out.add("slot " + slot + " is not the only slot for game " + game);
        }

        // The emulator titles lead the hall, so their ROM cards sit on the first row.
        for (int i = 0; i < EXPECTED_NES.length && i < slots; i++) {
            String expectedId = EXPECTED_NES[i][0];
            if (!GameCatalog.gameOfSlot(i).equals(expectedId))
                out.add("slot " + i + " is game " + GameCatalog.gameOfSlot(i)
                        + ", expected FC game " + expectedId);
        }
    }
}
