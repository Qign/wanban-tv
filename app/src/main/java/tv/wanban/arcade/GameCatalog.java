package tv.wanban.arcade;

/**
 * Hall layout plus the slot → game id → {@link GameMetadata} lookup.
 *
 * <p>There is exactly one data path for a card: {@link #metaOfSlot(int)} resolves
 * the hall position to its registry entry, and every visible attribute (name,
 * glyph, device badges, capability) is read from that entry. No parallel arrays,
 * no per-position name tables, so re-ordering the hall cannot desynchronise a
 * card from the game it launches.
 */
final class GameCatalog {
    static final int REMOTE = GameMetadata.DEV_REMOTE, KEYBOARD = GameMetadata.DEV_KEYBOARD,
            GAMEPAD = GameMetadata.DEV_GAMEPAD, MOUSE = GameMetadata.DEV_MOUSE;

    private GameCatalog() { }

    /** Metadata for a game id; 0 is the hall, which has no metadata of its own. */
    static GameMetadata meta(int game) { return GameRegistry.get().find(game); }

    static boolean immersive(int game) {
        GameMetadata metadata = meta(game);
        return metadata != null && metadata.immersive();
    }

    static boolean mouse(int game) {
        if (game == 0) return true;  // the hall is pointer driven
        GameMetadata metadata = meta(game);
        return metadata != null && metadata.mouse();
    }

    static int devices(int game) {
        if (game == 0) return REMOTE | KEYBOARD | GAMEPAD | MOUSE;
        GameMetadata metadata = meta(game);
        return metadata == null ? 0 : metadata.devices;
    }

    /* ---------------- hall layout ---------------- */

    /** Two wide cards per row: readable names, and enough rows to actually scroll. */
    static final int COLUMNS = 2;
    /* v0.3.0：卡片几何全部取自 UiTokens —— 内容区左线 = 导航栏 + 内容左内边距，
       卡片间距 24px，两列刚好铺满「画板宽 - 两侧安全边距」。 */
    static final float CARD_W = UiTokens.CARD_COL_W, CARD_H = 150f;
    /* v0.3.0（C 板）：内容区顶部让给 Hero 推荐区（150px），卡片行从 Hero 下沿开始。 */
 static final float CARD_LEFT = UiTokens.CONTENT_LEFT, CARD_TOP = UiTokens.CONTENT_TOP + 150f;
    static final float CARD_GAP_X = UiTokens.CARD_GAP, CARD_GAP_Y = UiTokens.CARD_GAP;

    /**
     * Hall display order: the two built-in FC titles lead, the rest keep the registry
     * order (which now ends with the online whitelist). Rebuilt lazily because the
     * whitelist registers its cards after the activity is created.
     */
    private static int[] order;
    private static int orderSize = -1;

    private static int[] order() {
        java.util.List<GameMetadata> all = GameRegistry.get().all();
        int n = all.size();
        int[] out = new int[n];
        boolean[] used = new boolean[n];
        int cursor = 0;
        for (int id = NesRom.FIRST_ID; id <= NesRom.LAST_ID && cursor < n; id++) {
            for (int i = 0; i < n; i++) {
                if (!used[i] && all.get(i).id == id) {
                    out[cursor++] = i;
                    used[i] = true;
                    break;
                }
            }
        }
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
    static void invalidate() {
        order = null;
        orderSize = -1;
    }

    /** Number of hall cards; a slot is the position in {@link #ORDER}. */
    static int slots() { return orderCache().length; }

    /** The registry entry a hall position shows; the only card data path. */
    static GameMetadata metaOfSlot(int slot) {
        return GameRegistry.get().all().get(orderCache()[clampSlot(slot)]);
    }

    /** Game id shown at a hall slot. */
    static int gameOfSlot(int slot) { return metaOfSlot(slot).id; }

    /** Card title shown at a hall slot. */
    static String titleOfSlot(int slot) { return metaOfSlot(slot).name; }

    /** Card icon glyph shown at a hall slot. */
    static String iconOfSlot(int slot) { return metaOfSlot(slot).icon; }

    /** Capability badges shown at a hall slot. */
    static int devicesOfSlot(int slot) { return metaOfSlot(slot).devices; }

    /** Reverse lookup used by self-check and tests; -1 when the game is not in the hall. */
    static int slotOfGame(int game) {
        for (int slot = 0; slot < orderCache().length; slot++)
            if (gameOfSlot(slot) == game) return slot;
        return -1;
    }

    private static int clampSlot(int slot) { return Math.max(0, Math.min(orderCache().length - 1, slot)); }

    static float cardX(int slot) { return CARD_LEFT + slot % COLUMNS * (CARD_W + CARD_GAP_X); }

    static float cardY(int slot) { return CARD_TOP + slot / COLUMNS * (CARD_H + CARD_GAP_Y); }

    /** Total height of the card stack; the hall scrolls when it exceeds the viewport. */
    static float contentHeight() {
        return orderCache().length == 0 ? 0f : cardY(orderCache().length - 1) + CARD_H;
    }

    /** Slot under a point, taking the current hall scroll offset into account. */
    static int cardAt(float x, float y, float scroll) {
        float shifted = y + scroll;
        for (int slot = 0; slot < orderCache().length; slot++)
            if (inside(x, shifted, cardX(slot), cardY(slot), CARD_W, CARD_H)) return slot;
        return -1;
    }

    static boolean inside(float x, float y, float left, float top, float width, float height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
