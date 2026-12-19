package tv.wanban.arcade;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * v0.2.5.1: 大厅三 Tab（我的游戏 / 市场 / 设置）的选中态与收藏数据。
 *
 * <p>只做纯逻辑，不碰 Android，单测可以直接构造：Tab 切换、收藏排序、
 * 方向键在"一行两个卡片 + 顶部 Tab 栏"之间怎么走都由这里决定，
 * {@code ArcadeView} 只负责把结果画出来。
 */
final class HallModel {
    static final int TAB_MINE = 0;
    static final int TAB_MARKET = 1;
    static final int TAB_SETTINGS = 2;
    static final int TAB_COUNT = 3;

    /** 2 列卡片；设置页是单列列表。 */
    static final int COLUMNS = 2;

    private static final String[] TITLES = {"我的游戏", "市场", "设置"};
    /** v0.3.0：左侧导航栏只有 104px 宽，两字标签才放得下。 */
    private static final String[] RAIL_TITLES = {"游戏", "市场", "设置"};

    // 首次进大厅的默认收藏：v0.2.5.4 起是 3 款网页游戏（小恐龙 + GamesOnTV + Surf）。
    static final int[] DEFAULT_FAVORITES = {
            WebGameModule.DINO_ID, WebGameModule.GAMES_ON_TV_ID, WebGameModule.SURF_ID,
    };

    /** v0.2.5.3 的默认收藏（带已下线的 17），升级时按"没动过"处理，换成新默认。 */
    private static final int LEGACY_WEB_COUNT = 4;

    /** v0.2.5.2 及更早的默认收藏（五子棋 6、贪吃蛇 1），升级时用来识别"没动过"。 */
    private static final int LEGACY_FAVORITE_A = 6;
    private static final int LEGACY_FAVORITE_B = 1;

    private final List<Integer> favorites = new ArrayList<Integer>();
    private final LinkedHashSet<Integer> favoriteSet = new LinkedHashSet<Integer>();

    /* v0.3.0（C 板）：大厅筛选 chips —— 全部 / 收藏 / 已就绪。 */
    static final int FILTER_ALL = 0, FILTER_FAVORITE = 1, FILTER_READY = 2, FILTER_COUNT = 3;
    static final String[] FILTER_TITLES = {"全部", "收藏", "已就绪"};

    private int tab = TAB_MINE;
    private boolean tabFocused;
    private int card;
    private int filter = FILTER_ALL;
    private int[] mineIds = new int[0];
    private int[] marketIds = new int[0];
    private int[] readyIds = new int[0];

    HallModel() {
        resetFavorites();
    }

    /** @param stored 形如 {@code "16,17"}；null 表示首次使用，回落到默认收藏。 */
    HallModel(String stored) {
        if (stored == null || isLegacyDefault(stored)) {
            resetFavorites();
            return;
        }
        if (stored.isEmpty()) return; // 用户清空过收藏，尊重为空
        for (String part : stored.split(",")) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            try {
                int gameId = Integer.parseInt(text);
                /* v0.2.5.4: 作废 id（17 Flappy Bird）不进收藏，避免下架游戏留在卡片堆里。 */
                if (WebGameModule.isRetired(gameId)) continue;
                addFavorite(gameId);
            } catch (NumberFormatException ignored) {
                // 脏数据忽略，不让一条坏 id 拖垮整个大厅
            }
        }
    }

    static String title(int tab) {
        int index = Math.max(0, Math.min(TAB_COUNT - 1, tab));
        return TITLES[index];
    }

    /** v0.3.0：左侧导航栏用的两字短标签。 */
    static String railTitle(int tab) {
        int index = Math.max(0, Math.min(TAB_COUNT - 1, tab));
        return RAIL_TITLES[index];
    }

    int tab() { return tab; }

    void setTab(int next) {
        tab = Math.max(0, Math.min(TAB_COUNT - 1, next));
        card = 0;
    }

    boolean tabFocused() { return tabFocused; }

    void setTabFocused(boolean focused) { tabFocused = focused; }

    int cardIndex() { return card; }

    void setCardIndex(int index) { card = Math.max(0, index); }

    void setMineIds(int[] ids) { mineIds = ids == null ? new int[0] : ids; }

    void setMarketIds(int[] ids) { marketIds = ids == null ? new int[0] : ids; }

    void setReadyIds(int[] ids) { readyIds = ids == null ? new int[0] : ids; }

    int[] mineIds() { return mineIds; }

    int[] marketIds() { return marketIds; }

    /** 当前 Tab 真正要画的卡片 id（设置页返回空数组）。 */
    int[] ids() {
        if (tab == TAB_SETTINGS) return EMPTY;
        int[] base = tab == TAB_MINE ? mineIds : marketIds;
        if (filter == FILTER_ALL) return base;
        int[] out = new int[base.length];
        int n = 0;
        for (int id : base) {
            if (filter == FILTER_FAVORITE ? favoriteSet.contains(id) : readyContains(id)) out[n++] = id;
        }
        if (n == out.length) return out;
        int[] trimmed = new int[n];
        System.arraycopy(out, 0, trimmed, 0, n);
        return trimmed;
    }

    private boolean readyContains(int gameId) {
        for (int id : readyIds) if (id == gameId) return true;
        return false;
    }

    int filter() { return filter; }

    String filterTitle(int index) {
        int i = Math.max(0, Math.min(FILTER_COUNT - 1, index));
        return FILTER_TITLES[i];
    }

    /** 切换筛选项；筛选项真的变化时把焦点收回第一张卡，避免停在已被筛掉的卡上。 */
    void setFilter(int next) {
        int v = ((next % FILTER_COUNT) + FILTER_COUNT) % FILTER_COUNT;
        if (v == filter) return;
        filter = v;
        card = 0;
    }

    private static final int[] EMPTY = new int[0];

    int selectedId() {
        int[] ids = ids();
        if (card < 0 || card >= ids.length) return -1;
        return ids[card];
    }

    int cardCount() {
        if (tab == TAB_SETTINGS) return SettingsPage.ROW_COUNT;
        return ids().length;
    }

    int columns() { return tab == TAB_SETTINGS ? 1 : COLUMNS; }

    boolean isFavorite(int gameId) { return favoriteSet.contains(gameId); }

    List<Integer> favorites() { return new ArrayList<Integer>(favorites); }

    void resetFavorites() {
        favorites.clear();
        favoriteSet.clear();
        for (int gameId : DEFAULT_FAVORITES) addFavorite(gameId);
    }

    /** @return true = 存下来的正好是老版本的默认收藏，说明用户没动过，可以换成新默认。 */
    static boolean isLegacyDefault(String stored) {
        if (stored == null) return false;
        List<Integer> ids = new ArrayList<Integer>();
        for (String part : stored.split(",")) {
            String text = part.trim();
            if (text.isEmpty()) continue;
            try {
                ids.add(Integer.parseInt(text));
            } catch (NumberFormatException bad) {
                return false;
            }
        }
        if (ids.size() == 2
                && ids.contains(Integer.valueOf(LEGACY_FAVORITE_A))
                && ids.contains(Integer.valueOf(LEGACY_FAVORITE_B))) return true;
        /* v0.2.5.4: 0.2.5.3 的默认收藏 9/16/17/18 里带着已下线的 17，同样视为"没动过"。 */
        return ids.size() == LEGACY_WEB_COUNT
                && ids.contains(Integer.valueOf(WebGameModule.DINO_ID))
                && ids.contains(Integer.valueOf(WebGameModule.GAMES_ON_TV_ID))
                && ids.contains(Integer.valueOf(WebGameModule.RETIRED_ID))
                && ids.contains(Integer.valueOf(WebGameModule.SURF_ID));
    }

    void addFavorite(int gameId) {
        if (gameId <= 0 || !favoriteSet.add(gameId)) return;
        favorites.add(gameId);
    }

    /** @return true = 现在已收藏，false = 刚刚取消。
     */
    boolean toggleFavorite(int gameId) {
        if (gameId <= 0) return false;
        if (favoriteSet.remove(gameId)) {
            favorites.remove(Integer.valueOf(gameId));
            return false;
        }
        favorites.add(gameId);
        favoriteSet.add(gameId);
        return true;
    }

    String persist() {
        StringBuilder out = new StringBuilder();
        for (Integer id : favorites) {
            if (out.length() > 0) out.append(',');
            out.append(id);
        }
        return out.toString();
    }

    /**
     * 「我的游戏」顺序：收藏在前（按收藏先后），其余按注册表顺序。
     *
     * @param available 真正可以启动的 id（预置小游戏 + 已下载 FC + 网页恐龙）
     */
    static int[] order(List<Integer> registered, List<Integer> favorites, List<Integer> available) {
        LinkedHashSet<Integer> ids = new LinkedHashSet<Integer>();
        for (Integer id : favorites) {
            if (id != null && available.contains(id)) ids.add(id);
        }
        for (Integer id : registered) {
            if (id != null && available.contains(id)) ids.add(id);
        }
        int[] out = new int[ids.size()];
        int i = 0;
        for (Integer id : ids) out[i++] = id;
        return out;
    }

    /* ---------- 方向键 ---------- */

    void moveLeft() {
        if (tabFocused) {
            setTab((tab + TAB_COUNT - 1) % TAB_COUNT);
            return;
        }
        if (card % columns() > 0) card--;
    }

    void moveRight() {
        if (tabFocused) {
            setTab((tab + 1) % TAB_COUNT);
            return;
        }
        int cols = columns();
        if (card % cols < cols - 1 && card + 1 < cardCount()) card++;
    }

    void moveUp() {
        if (tabFocused) return;
        if (card - columns() >= 0) card -= columns();
        else tabFocused = true;
    }

    void moveDown() {
        if (tabFocused) {
            tabFocused = false;
            return;
        }
        if (card + columns() < cardCount()) card += columns();
    }

    /** 卡片区左上角，供绘图层复用；索引越界时按 0 处理。 */
    float cardX(int index) {
        int slot = Math.max(0, index);
        return GameCatalog.CARD_LEFT + (slot % COLUMNS) * (GameCatalog.CARD_W + GameCatalog.CARD_GAP_X);
    }

    float cardY(int index) {
        int slot = Math.max(0, index);
        return GameCatalog.CARD_TOP + (slot / COLUMNS) * (GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y);
    }

    static float contentHeight(int count) {
        int rows = (Math.max(0, count) + COLUMNS - 1) / COLUMNS;
        if (rows == 0) return 0f;
        return GameCatalog.CARD_TOP + rows * GameCatalog.CARD_H + (rows - 1) * GameCatalog.CARD_GAP_Y;
    }

    /** 命中测试：返回卡片索引，未命中 -1。 */
    int cardAt(float x, float y, float scroll) {
        int count = cardCount();
        if (tab == TAB_SETTINGS) return SettingsPage.rowAt(y + scroll);
        for (int i = 0; i < count; i++) {
            float left = cardX(i), top = cardY(i) - scroll;
            if (x >= left && x <= left + GameCatalog.CARD_W
                    && y >= top && y <= top + GameCatalog.CARD_H) return i;
        }
        return -1;
    }
}
