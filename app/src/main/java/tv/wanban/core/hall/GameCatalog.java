package tv.wanban.core.hall;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.ui.UiTokens;

/**
 * Hall layout plus the slot → game id → {@link GameMetadata} lookup.
 *
 * <p>There is exactly one data path for a card: {@link #metaOfSlot(int)} resolves
 * the hall position to its registry entry, and every visible attribute (name,
 * glyph, device badges, capability) is read from that entry. No parallel arrays,
 * no per-position name tables, so re-ordering the hall cannot desynchronise a
 * card from the game it launches.
 */
public final class GameCatalog {
    public static final int REMOTE = GameMetadata.DEV_REMOTE, KEYBOARD = GameMetadata.DEV_KEYBOARD,
            GAMEPAD = GameMetadata.DEV_GAMEPAD, MOUSE = GameMetadata.DEV_MOUSE;

    private GameCatalog() { }

    /** Metadata for a game id; null / empty is the hall, which has no metadata of its own. */
    public static GameMetadata meta(String game) {
        return game == null || game.isEmpty() ? null : GameRegistry.get().find(game);
    }

    public static boolean immersive(String game) {
        GameMetadata metadata = meta(game);
        return metadata != null && metadata.immersive();
    }

    public static boolean mouse(String game) {
        if (game == null || game.isEmpty()) return true;  // the hall is pointer driven
        GameMetadata metadata = meta(game);
        return metadata != null && metadata.mouse();
    }

    public static int devices(String game) {
        if (game == null || game.isEmpty()) return REMOTE | KEYBOARD | GAMEPAD | MOUSE;
        GameMetadata metadata = meta(game);
        return metadata == null ? 0 : metadata.devices;
    }

    /* ---------------- hall layout ---------------- */

    /**
     * v0.2.6.6（1220 反馈 2）：取消右侧滚动条后，一行放五张，横向仍铺满 128→1792 画板区间。
     */
    public static final int COLUMNS = 5;
    /*
     * v4（C 板 322×253）：卡片 322×253 画板 px，封面 306×172，卡与卡横向 24、纵向 54。
     * v0.2.6.6：五列后卡片宽度由内容区反算 —— (1920 − 128×2 − 24×4) ÷ 5 = 313.6 画板 px，
     * 封面宽度跟着卡片内缩两倍 CARD_PAD 走，高度仍是 172。
     */
    public static final float CARD_W = ((1920f - 2f * 128f - (COLUMNS - 1) * 24f) / COLUMNS)
            * UiTokens.BOARD_TO_DESIGN;
    public static final float CARD_H = 253f * UiTokens.BOARD_TO_DESIGN;
    /* 卡片行起点：第一区标题 (128,194)，卡片行 (128,224)。 */
    public static final float CARD_LEFT = 128f * UiTokens.BOARD_TO_DESIGN;
    /* v0.2.6.4（1220 反馈 3）：顶部导航画进滚动内容里，卡片区整体下移一个 TOPBAR_H，避免被导航压住。
       v0.2.6.6（1220 反馈 3）：标题与分区标签原来贴得太靠上，整块再下移 16 画板 px（224 → 240）。 */
    public static final float CARD_TOP = UiTokens.TOPBAR_H + 240f * UiTokens.BOARD_TO_DESIGN;
    public static final float CARD_GAP_X = 24f * UiTokens.BOARD_TO_DESIGN;
    public static final float CARD_GAP_Y = 54f * UiTokens.BOARD_TO_DESIGN;
    /** 分区标题基线与卡片行之间留白：画板 194 → 224。 */
    static final float SECTION_HEAD_GAP = 30f * UiTokens.BOARD_TO_DESIGN;
    /** 卡片内边距：封面相对卡内 (8,8)。 */
    static final float CARD_PAD = 8f * UiTokens.BOARD_TO_DESIGN;
    /** 封面 306×172，圆角 14，16:9 cover 居中裁切。v0.2.6.6：宽度跟随五列卡片内缩。 */
    static final float COVER_W = CARD_W - 2f * CARD_PAD;
    static final float COVER_H = 172f * UiTokens.BOARD_TO_DESIGN;
    static final float COVER_RADIUS = 14f * UiTokens.BOARD_TO_DESIGN;
    /** 分类角标：相对卡内 (14,14)、96×24，胶囊形。 */
    static final float BADGE_X = 14f * UiTokens.BOARD_TO_DESIGN;
    static final float BADGE_Y = 14f * UiTokens.BOARD_TO_DESIGN;
    static final float BADGE_W = 96f * UiTokens.BOARD_TO_DESIGN;
    static final float BADGE_H = 24f * UiTokens.BOARD_TO_DESIGN;
    static final float BADGE_TEXT = 26f * UiTokens.BOARD_TO_DESIGN;
    /** 卡内文字：游戏名 (22,194)、元信息 (22,224)（相对卡片左上角）。 */
    static final float CARD_NAME_X = 22f * UiTokens.BOARD_TO_DESIGN;
    static final float CARD_NAME_Y = 194f * UiTokens.BOARD_TO_DESIGN;
    static final float CARD_NAME_SIZE = 30f * UiTokens.BOARD_TO_DESIGN;
    static final float CARD_META_Y = 224f * UiTokens.BOARD_TO_DESIGN;
    static final float CARD_META_SIZE = 22f * UiTokens.BOARD_TO_DESIGN;
    /** 无封面水印：封面内基线 y=56 画板 px，字号 48。 */
    /* v0.2.6.4（1220 反馈 2）：无图模式的水印名原来贴着封面上沿，反馈要求往下，压到封面竖向中部。 */
    public static final float COVER_NAME_Y = 96f * UiTokens.BOARD_TO_DESIGN;
    static final float COVER_NAME_SIZE = 48f * UiTokens.BOARD_TO_DESIGN;
    /** 支持方式图标组：32×32、间距 6，右下距封面边 10。 */
    static final float DEVICE_ICON = 32f * UiTokens.BOARD_TO_DESIGN;
    static final float DEVICE_GAP = 6f * UiTokens.BOARD_TO_DESIGN;
    static final float DEVICE_INSET = 10f * UiTokens.BOARD_TO_DESIGN;
    /** 分区标题字号：画板 24。 */
    static final float SECTION_TITLE_SIZE = 34f * UiTokens.BOARD_TO_DESIGN;
    /** 分区计数标签字号：画板 18。 */
    static final float SECTION_COUNT_SIZE = 26f * UiTokens.BOARD_TO_DESIGN;

    /**
     * Hall display order: the registry order (which ends with the online whitelist).
     * Rebuilt lazily because the whitelist registers its cards after the activity is
     * created. v0.4.0.3 起内置 FC 已下线，不再有"内置优先"的前置段。
     */
    private static int[] order;
    private static int orderSize = -1;

    private static int[] order() {
        java.util.List<GameMetadata> all = GameRegistry.get().all();
        int n = all.size();
        int[] out = new int[n];
        boolean[] used = new boolean[n];
        int cursor = 0;
        for (int i = 0; i < n && cursor < n; i++) if (!used[i]) out[cursor++] = i;
        return out;
    }

    /** Cached order, rebuilt whenever the registry size changes. */
    static int[] orderCache() {
        int size = GameRegistry.get().size();
        if (order == null || orderSize != size) {
            order = order();
            orderSize = size;
        }
        return order;
    }

    /** Drops the cached order; called after the online whitelist registers. */
    public static void invalidate() {
        order = null;
        orderSize = -1;
    }

    /** Number of hall cards; a slot is the position in {@link #ORDER}. */
    public static int slots() { return orderCache().length; }

    /** The registry entry a hall position shows; the only card data path. */
    public static GameMetadata metaOfSlot(int slot) {
        return GameRegistry.get().all().get(orderCache()[clampSlot(slot)]);
    }

    /** Game id shown at a hall slot. */
    public static String gameOfSlot(int slot) { return metaOfSlot(slot).id; }

    /** Card title shown at a hall slot. */
    public static String titleOfSlot(int slot) { return metaOfSlot(slot).name; }

    /** Card icon glyph shown at a hall slot. */
    public static String iconOfSlot(int slot) { return metaOfSlot(slot).icon; }

    /** Capability badges shown at a hall slot. */
    public static int devicesOfSlot(int slot) { return metaOfSlot(slot).devices; }

    /** Reverse lookup used by self-check and tests; -1 when the game is not in the hall. */
    public static int slotOfGame(String game) {
        if (game == null) return -1;
        for (int slot = 0; slot < orderCache().length; slot++)
            if (game.equals(gameOfSlot(slot))) return slot;
        return -1;
    }

    private static int clampSlot(int slot) { return Math.max(0, Math.min(orderCache().length - 1, slot)); }

    public static float cardX(int slot) { return CARD_LEFT + slot % COLUMNS * (CARD_W + CARD_GAP_X); }

    public static float cardY(int slot) { return CARD_TOP + slot / COLUMNS * (CARD_H + CARD_GAP_Y); }

    /** Total height of the card stack; the hall scrolls when it exceeds the viewport. */
    static float contentHeight() {
        return orderCache().length == 0 ? 0f : cardY(orderCache().length - 1) + CARD_H;
    }

    /** Slot under a point, taking the current hall scroll offset into account. */
    public static int cardAt(float x, float y, float scroll) {
        float shifted = y + scroll;
        for (int slot = 0; slot < orderCache().length; slot++)
            if (inside(x, shifted, cardX(slot), cardY(slot), CARD_W, CARD_H)) return slot;
        return -1;
    }

    public static boolean inside(float x, float y, float left, float top, float width, float height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
