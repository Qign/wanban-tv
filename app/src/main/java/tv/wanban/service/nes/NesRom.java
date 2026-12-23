package tv.wanban.service.nes;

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
public final class NesRom {
    public static final String RIGHTS_NOTICE = "RIGHTS UNVERIFIED";

    static final String ASSET_DIR = "roms/";

    /** C-01：字符串 id（slug 规则，与 fc-rom 清单一致），不再有数字号段。 */
    public final String id;
    public final String name;
    public final String icon;
    public final String asset;

    private NesRom(String id, String name, String icon, String asset) {
        this.id = id;
        this.name = name;
        this.icon = icon;
        this.asset = asset;
    }

    public static final NesRom[] ALL = {};

    public static NesRom byId(String id) {
        for (NesRom rom : ALL) if (rom.id.equals(id)) return rom;
        return null;
    }

    /** Asset path handed to the core; derived from the row, never stored twice. */
    public String assetPath() { return ASSET_DIR + asset; }
}
