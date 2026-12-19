package tv.wanban.arcade;

/**
 * A5: the ROMs shipped inside the APK.
 *
 * <p>This table is the single source of truth for the emulator titles: game id,
 * card name, card glyph and ROM asset live on the same row, so a hall card can
 * never show one title while the core boots another.
 *
 * <p>Both titles are copyrighted commercial releases; they are bundled as a
 * user-approved temporary arrangement until stage B replaces them, so every
 * card and the in-game corner carry a {@link #RIGHTS_NOTICE} marker.
 */
final class NesRom {
    static final String RIGHTS_NOTICE = "RIGHTS UNVERIFIED";

    /** Ids owned by the emulator module. */
    static final int FIRST_ID = 14;
    static final int LAST_ID = FIRST_ID + 1;

    static final String ASSET_DIR = "roms/";

    final int id;
    final String name;
    final String icon;
    final String asset;

    private NesRom(int id, String name, String icon, String asset) {
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.asset = asset;
    }

    static final NesRom[] ALL = {
            new NesRom(FIRST_ID, "坦克大战·FC", "战", "battle_city.nes"),
            new NesRom(FIRST_ID + 1, "炸弹人·FC", "弹", "bomberman.nes"),
    };

    static NesRom byId(int id) {
        for (NesRom rom : ALL) if (rom.id == id) return rom;
        return null;
    }

    /** Asset path handed to the core; derived from the row, never stored twice. */
    String assetPath() { return ASSET_DIR + asset; }

    static boolean isNesId(int id) { return id >= FIRST_ID && id <= LAST_ID; }
}
