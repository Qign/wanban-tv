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
import tv.wanban.service.market.AppIdRegistry;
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

    /* v0.2.5.4: 17 号 Flappy Bird 下线，槽位从 18 减到 17；
   v0.3.0.10 / v0.3.0.11: 网页应用来回增删（19 快手web、20 抖音web 先上后下）；
   v0.4.0: 19 / 20 两款短视频网页应用整体下线，网页应用回到 3 条，注册表总数 17。
   v0.4.0.1: 新增 21 快手（PC 网页版，桌面 UA），网页应用 4 条，注册表总数 18。
   v0.4.0.3: 新增 22 节奏接物 · TV（离线内置 H5），网页应用 5 条；内置 FC 14 / 15 下线，注册表总数 17；作废仍是 17 / 19 / 20。
   v0.4.0.5: 10 迷宫追逐移出宿主（改为 wanban-apps 渠道 DEX 小应用），10 号永久作废，注册表总数 16。
   v0.4.2: 内置 Java 小游戏 1-8 / 11-13 整体移出主包（归档到 D:\AI\待分发），id 永久作废；
   注册表只剩 5 款内嵌网页应用（9 小恐龙 / 16 GamesOnTV / 18 Surf / 21 快手 / 22 节奏接物）。
   EXPECTED_COUNT 是「id 上界」基准，EXPECTED_ROWS 是「行数下限」基准：
   上界 = 22（末位网页应用 节奏接物），行数下限钉 5（14 / 15 内置 FC 下线，1-10 / 11 / 12 / 13 / 17 / 19 / 20 永久作废）——
   下限只用来发现"行数塌了"，多出一行不是问题，所以新增游戏不必抬高它。 */
    public static final int EXPECTED_COUNT = 22;

    /** 注册表应有的内置行数下限：id 1..22 减掉永久作废的 1-8 / 10-13 / 17 / 19 / 20 与下线的 14 / 15 实为 5 行。 */
    public static final int EXPECTED_ROWS = 5;

    /** 已下架 / 已移出且永不复用的内置 id。 */
    static final int[] RETIRED_IDS = {1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13};

    public static boolean isRetiredId(int id) {
        for (int retired : RETIRED_IDS) if (id == retired) return true;
        return false;
    }

    /* v0.4.2：id 1-8 / 11-13 已移出主包（RETIRED_IDS），对应槽位只留空占位；
       唯一还在册的 1-13 号内容是 9 小恐龙（网页封装）。 */
    public static final String[] EXPECTED_NAMES = {
            "", "", "", "", "", "", "",
            "", "小恐龙", "", "", "", "",
    };

    public static final String[] EXPECTED_ICONS = {
            "", "", "", "", "", "", "",
            "", "恐", "", "", "", "",
    };

    /** id → module owner: null means retired / no engine module; RemoteGameModule = embedded WebView marker. */
    public static final Class<?>[] EXPECTED_MODULES = {
            null, null, null, null, null, null, null,
            null, RemoteGameModule.class, null, null, null, null,
    };

    /** v0.2.5.3: the embedded web games that follow the FC rows, checked as one record. */
    static final String[][] EXPECTED_WEB = {
            // id, name, icon（v0.2.5.4 起 17 Flappy Bird 已下线，不在此表）
            {"16", "GamesOnTV", "视"},
            {"18", "Surf", "浪"},
            // v0.4.0.1: 快手 PC 网页版（21），桌面 UA；19（旧快手web）已作废，别再混进这张表。
            {"21", "快手", "快"},
            // v0.4.0.3: 节奏接物 · TV（22），离线内置 H5——页面来自 assets/webgame，断网可玩。
            {"22", "节奏接物", "节"},
    };

    static final String[][] EXPECTED_NES = {
            // v0.4.0.3: 内置 FC（14 坦克大战·FC / 15 炸弹人·FC）已下线，改由市场下载，此处不再钉任何内置行。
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

    /* 1. the registry itself: ids, names, glyphs and module owners */
    private static void checkRegistry(List<String> out) {
        List<GameMetadata> all = GameRegistry.get().all();
        /* A5: the online whitelist registers ids 100+ after this table, so the built-in
           15 rows are the floor, not the ceiling. Extra rows are still vetted below. */
        if (all.size() < EXPECTED_ROWS)
            out.add("registry has " + all.size() + " games, expected at least " + EXPECTED_ROWS);

        Set<Integer> ids = new HashSet<>();
        for (GameMetadata meta : all) {
            if (meta == null) { out.add("registry contains a null entry"); continue; }
            if (!ids.add(meta.id)) out.add("duplicate game id " + meta.id);
            if (meta.name == null || meta.name.isEmpty()) out.add("game " + meta.id + " has no name");
            if (meta.icon == null || meta.icon.isEmpty()) out.add("game " + meta.id + " has no icon");
            if (meta.devices == 0) out.add("game " + meta.id + " declares no device");

            if (isRetiredId(meta.id)) {
                out.add("retired game id " + meta.id + " is registered again");
            } else if (meta.id >= 1 && meta.id <= EXPECTED_NAMES.length) {
                int index = meta.id - 1;
                if (!EXPECTED_NAMES[index].equals(meta.name))
                    out.add("game " + meta.id + " is named '" + meta.name
                            + "', expected '" + EXPECTED_NAMES[index] + "'");
                if (!EXPECTED_ICONS[index].equals(meta.icon))
                    out.add("game " + meta.id + " glyph is '" + meta.icon
                            + "', expected '" + EXPECTED_ICONS[index] + "'");
                if (EXPECTED_MODULES[index] != meta.module)
                    out.add("game " + meta.id + " module is " + meta.module
                            + ", expected " + EXPECTED_MODULES[index]);
            } else if (meta.id > EXPECTED_COUNT) {
                /* A5: rows added at runtime (the online FC library) must still dispatch
                   to the emulator module, or tapping the card would boot nothing.
                   v0.4.0: 内嵌网页游戏（9 / 16 / 18）现在都落在 EXPECTED_COUNT 以内，
                   这条分支只处理运行时新增的在线 FC 图书馆条目。 */
                /* v0.4.0.5: 300..499 是 wanban-apps 渠道的 DEX 小应用槽位，由 DexRuntime 分发。 */
                if (!AppIdRegistry.isAppSlot(meta.id) && !WebGameModule.isWeb(meta.id)
                        && meta.module != NesGameModule.class)
                    out.add("online game " + meta.id + " does not dispatch to NesGameModule");
            }
        }
        /* v0.2.5.4: 17 (Flappy Bird) 永久作废，连续性检查跳过它，别把下架当成缺表。
           v0.4.0.3: 14 / 15 内置 FC 下线，同样按作废号位跳过。 */
        for (int id = 1; id <= EXPECTED_COUNT; id++)
            if (!ids.contains(id) && !isRetiredId(id) && !WebGameModule.isRetired(id) && !NesRom.isRetired(id))
                out.add("missing game id " + id);

        /* v0.2.5.3: the embedded web games own no engine module, so they are vetted by
           card text plus the WebGameModule contract (id recognised, url present). */
        for (String[] expected : EXPECTED_WEB) {
            int id = Integer.parseInt(expected[0]);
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
        if (NesRom.LAST_ID - NesRom.FIRST_ID + 1 != NesRom.ALL.length)
            out.add("NesRom id range does not cover its rows");

        for (int i = 0; i < EXPECTED_NES.length; i++) {
            String[] expected = EXPECTED_NES[i];
            int expectedId = Integer.parseInt(expected[0]);
            if (i >= NesRom.ALL.length) { out.add("NesRom row " + i + " missing"); continue; }
            NesRom rom = NesRom.ALL[i];
            if (rom.id != expectedId)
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

        Set<Integer> seen = new HashSet<>();
        for (int slot = 0; slot < slots; slot++) {
            GameMetadata meta = GameCatalog.metaOfSlot(slot);
            if (meta == null) { out.add("slot " + slot + " has no metadata"); continue; }
            int game = GameCatalog.gameOfSlot(slot);
            if (!seen.add(game)) out.add("game " + game + " appears twice in the hall");
            if (game != meta.id)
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
            int expectedId = Integer.parseInt(EXPECTED_NES[i][0]);
            if (GameCatalog.gameOfSlot(i) != expectedId)
                out.add("slot " + i + " is game " + GameCatalog.gameOfSlot(i)
                        + ", expected FC game " + expectedId);
        }
    }
}
