package tv.wanban.arcade;

/**
 * A5: the ROMs shipped inside the APK.
 *
 * <p>This table is the single source of truth for the emulator titles: game id,
 * card name, card glyph and ROM asset live on the same row, so a hall card can
 * never show one title while the core boots another.
 *
 * <p>v0.4.0.3: 内置的两个商业 ROM（坦克大战、炸弹人）已随反馈下线，玩家改到市场自行下载，
 * 因此这里不再预置任何条目；{@link #RIGHTS_NOTICE} 仍保留，供市场下载的 ROM 卡片使用。
 * {@code .nes} 资源文件本体暂未删除，仅从清单/注册/索引中摘除。
 */
final class NesRom {
    static final String RIGHTS_NOTICE = "RIGHTS UNVERIFIED";

    /** Ids owned by the emulator module. 空区间表示当前没有内置 ROM。 */
    static final int FIRST_ID = 14;
    static final int LAST_ID = FIRST_ID - 1;

    /** v0.4.0.3：14 / 15 已随反馈下线，号位永久作废，不许新游戏复用（老收藏里可能还存着它们）。 */
    static final int[] RETIRED_IDS = {14, 15};

    static boolean isRetired(int id) {
        for (int retired : RETIRED_IDS) if (id == retired) return true;
        return false;
    }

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

    static final NesRom[] ALL = {};

    static NesRom byId(int id) {
        for (NesRom rom : ALL) if (rom.id == id) return rom;
        return null;
    }

    /** Asset path handed to the core; derived from the row, never stored twice. */
    String assetPath() { return ASSET_DIR + asset; }

    static boolean isNesId(int id) { return id >= FIRST_ID && id <= LAST_ID; }
}
