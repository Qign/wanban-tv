package tv.wanban.core.hall;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.ui.UiTokens;

/**
 * Hall layout plus the slot → game id → {@link GameMetadata} lookup.
 *
 * <p>There is exactly one data path for a card: {@link #metaOfSlot(int)} resolves
 * the hall position to its registry entry, and every visible attribute (name,
 * icon, capability) is read from that entry. No parallel arrays, no per-position
 * name tables, so re-ordering the hall cannot desynchronise a card from the game
 * it launches.
 *
 * <p>v2 完整稿（D-049 / 规范 §14）：统一图标卡、6 列栅格——长条背景块 240×136 r32，
 * 方形图标 112 r28，名称在块下 16、字号 28（{@code type/tv/title-s}），行高 196。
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

    /* ---------------- hall layout（v2 统一图标卡 · 规范 §14.2 / §14.3） ---------------- */

    /** §14.3：6 列栅格。 */
    /** Legacy market/search geometry. Adaptive pages supply their own grid. */
    public static final int COLUMNS = 6;
    static int columns(HostLayout grid) { return grid == null ? COLUMNS : grid.columns; }
    static float columnX(HostLayout grid, int column) {
        return grid == null ? CARD_LEFT + PLATE_INSET + column * PITCH_X : grid.cardX(column);
    }

    /** 列间距（画板 px）；6 列栅格沿用 24 槽距（§14.3 v2.3）。 */
    public static final float COL_GAP = 24f * UiTokens.BOARD_TO_DESIGN;
    /** 列宽 257.33 = (1664 − 5×24) / 6。 */
    public static final float CELL_W = 257.33333f * UiTokens.BOARD_TO_DESIGN;
    /** 列步距 281.33 = 列宽 + 列间距。 */
    public static final float PITCH_X = CELL_W + COL_GAP;
    /** 长条背景块 240×136（画板 px）。 */
    public static final float PLATE_W = 240f * UiTokens.BOARD_TO_DESIGN;
    public static final float PLATE_H = 136f * UiTokens.BOARD_TO_DESIGN;
    /** 行高 196（画板 px）。 */
    public static final float ROW_H = 196f * UiTokens.BOARD_TO_DESIGN;
    /** 块在列内的水平缩进 = (列宽 − 块宽) / 2 = 8.67 画板 px。 */
    public static final float PLATE_INSET = (CELL_W - PLATE_W) / 2f;

    /** 卡片可点区域（背景块）宽高——命中测试以块为准，名称行不参与命中。 */
    public static final float CARD_W = PLATE_W;
    public static final float CARD_H = PLATE_H;
    /** 内容区左线 128（画板 px）。 */
    public static final float CARD_LEFT = 128f * UiTokens.BOARD_TO_DESIGN;
    /** 第一行卡片的顶边（画板 336）；注意它已是页面绝对坐标（顶栏 0–88、标题 132–244 之后）。 */
    public static final float CARD_TOP = 336f * UiTokens.BOARD_TO_DESIGN;
    /** 块间距 41.33（= 24 + 8.67×2）。 */
    public static final float CARD_GAP_X = PITCH_X - PLATE_W;
    /** 块与下一行之间的空隙 = 行高 − 块高 = 60（画板 px）。 */
    public static final float CARD_GAP_Y = ROW_H - PLATE_H;
    /** 分区标题顶边到第一行卡片的距离 64（画板 px）：272 → 336。 */
    static final float SECTION_HEAD_GAP = 64f * UiTokens.BOARD_TO_DESIGN;
    /** 一节最后一行到下一节标题的间距 44（画板 px）：336+196+44 = 576。 */
    static final float SECTION_TAIL_GAP = 44f * UiTokens.BOARD_TO_DESIGN;
    /** 有页签行时内容起点下移到 352（画板 px，§14.12）。 */
    public static final float ROW_TOP_WITH_TABS = 352f * UiTokens.BOARD_TO_DESIGN;
    /** 无分区标题的平铺首行 top（画板 336 / 有页签 352，由 HallModel 决定）。 */
    public static final float ROW_TOP = CARD_TOP;

    /** 长条背景块圆角 32（§3.2 组件例外档）。 */
    public static final float PLATE_RADIUS = UiTokens.Shape.CARD_PLATE;
    /** 方形图标 112×112、圆角 28（块内居中：块内 x=64、y=12）。 */
    public static final float ICON_SIZE = 112f * UiTokens.BOARD_TO_DESIGN;
    public static final float ICON_RADIUS = UiTokens.Shape.CARD_ICON;
    /** 名称在块下 16。 */
    public static final float NAME_GAP = 16f * UiTokens.BOARD_TO_DESIGN;
    /** 名称字阶：type/tv/title-s（28 / 40，画板 px）。 */
    public static final UiTokens.TypeToken NAME_TYPE = UiTokens.Type.TV_TITLE_S;
    /** 回退首字：60px / 行高 72（§14.5）。 */
    public static final float FALLBACK_LETTER_SIZE = 60f * UiTokens.BOARD_TO_DESIGN;
    /** 自带图标两层素材不存在时的回退：仍用中性面 + 无首字（由绘制层判断）。 */
    /** 状态标记（§14.6）：可更新红点 12、右上内距上 10 / 右 20。 */
    public static final float DOT_SIZE = 12f * UiTokens.BOARD_TO_DESIGN;
    public static final float DOT_INSET_TOP = 10f * UiTokens.BOARD_TO_DESIGN;
    public static final float DOT_INSET_RIGHT = 20f * UiTokens.BOARD_TO_DESIGN;
    /** 下载中进度条 200×5、距块底 6。 */
    public static final float BAR_W = 200f * UiTokens.BOARD_TO_DESIGN;
    public static final float BAR_H = 5f * UiTokens.BOARD_TO_DESIGN;
    public static final float BAR_INSET_BOTTOM = 6f * UiTokens.BOARD_TO_DESIGN;
    /** 失败标记 20px 圆 + 白色 !（14px / 700），右上内距上 10 / 右 19。 */
    public static final float FAIL_SIZE = 20f * UiTokens.BOARD_TO_DESIGN;
    public static final float FAIL_INSET_RIGHT = 19f * UiTokens.BOARD_TO_DESIGN;
    public static final float FAIL_TEXT_SIZE = 14f * UiTokens.BOARD_TO_DESIGN;

    /**
     * Hall display order: the registry order (which ends with the online whitelist).
     * Rebuilt lazily because the whitelist registers its cards after the activity is
     * created.
     */
    private static int[] order;
    private static java.util.Map<String, Integer> slotById;
    private static int orderSize = -1;

    private static int[] order() {
        int n = GameRegistry.get().size();
        int[] out = new int[n];
        java.util.Map<String, Integer> byId = new java.util.HashMap<String, Integer>();
        for (int i = 0; i < n; i++) {
            out[i] = i;
            GameMetadata meta = GameRegistry.get().at(i);
            if (meta != null && meta.id != null) byId.put(meta.id, i);
        }
        slotById = byId;
        return out;
    }

    /** Cached order, rebuilt whenever the registry size changes. */
    static synchronized int[] orderCache() {
        int size = GameRegistry.get().size();
        if (order == null || slotById == null || orderSize != size) {
            order = order();
            orderSize = size;
        }
        return order;
    }

    /** Drops the cached order; called after the online whitelist registers. */
    public static synchronized void invalidate() {
        order = null;
        slotById = null;
        orderSize = -1;
    }

    /** Number of hall cards; a slot is the position in the registry order. */
    public static int slots() { return orderCache().length; }

    /** The registry entry a hall position shows; the only card data path（O(1) 直取，不复制全表）. */
    public static GameMetadata metaOfSlot(int slot) {
        int[] order = orderCache();
        if (order.length == 0) return null;
        int index = order[Math.max(0, Math.min(order.length - 1, slot))];
        return GameRegistry.get().at(index);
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
        orderCache();
        Integer slot = slotById == null ? null : slotById.get(game);
        return slot == null ? -1 : slot;
    }

    /** 槽位 0 所在列的块左边（供单测与旧接口用；网格排布以 {@code HallModel} 为准）。 */
    public static float cardX(int slot) {
        return columnX(null, slot % columns(null));
    }

    /** 槽位 0 所在行的块顶边。 */
    public static float cardY(int slot) {
        return CARD_TOP + (slot / columns(null)) * ROW_H;
    }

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
