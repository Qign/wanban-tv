package tv.wanban.core.hall;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.settings.SettingsScreen;
import tv.wanban.service.web.WebGameModule;

/**
 * v0.2.5.1: 大厅三 Tab（我的游戏 / 市场 / 设置）的选中态与收藏数据。
 *
 * <p>只做纯逻辑，不碰 Android，单测可以直接构造：Tab 切换、收藏排序、
 * 方向键在"一行两个卡片 + 顶部 Tab 栏"之间怎么走都由这里决定，
 * {@code ArcadeView} 只负责把结果画出来。
 */
public final class HallModel {
    public static final int TAB_MINE = 0;
    static final int TAB_MARKET = 1;
    static final int TAB_SETTINGS = 2;
    static final int TAB_COUNT = 3;

    /** v0.2.6.6（1220 反馈 2）：取消右侧滚动条，一行五张；设置页仍是单列列表。 */
    static final int COLUMNS = 5;

    private static final String[] TITLES = {"我的游戏", "市场", "设置"};
    /** v0.3.0：左侧导航栏只有 104px 宽，两字标签才放得下。 */
    private static final String[] RAIL_TITLES = {"游戏", "市场", "设置"};

    /*
     * v4（C 板）：我的游戏页内分「收藏」「全部」两区，不再做类型分类。
     * 收藏区置顶，全部区放除收藏外的其余游戏；两区标题右侧都标数量。
     */
    static final int SECTION_FAVORITE = 0, SECTION_ALL = 1, SECTION_COUNT = 2;
    /**
     * v0.2.6.6（1220 反馈 3）：「全部」这两个字读起来含糊，改成「其余」；
     * 标题块同时跟着卡片区整体下移 16 画板 px，不再贴着顶栏往上顶。
     */
    static final String[] SECTION_TITLES = {"收藏", "其余"};
    /** 分区标题基线：收藏 (128,210)、其余 (128,517)，画板坐标。 */
    static final float SECTION_Y_0 = 210f * UiTokens.BOARD_TO_DESIGN;
    static final float SECTION_Y_1 = 517f * UiTokens.BOARD_TO_DESIGN;
    /** 计数标签基线比标题低 4px。 */
    static final float SECTION_COUNT_DY = 4f * UiTokens.BOARD_TO_DESIGN;

    /**
     * 首次进大厅的默认收藏：只留宿主内置的离线 H5「节奏接物 · TV」。
     *
     * <p>v0.5.0.4：在线网页应用（小恐龙 / GamesOnTV / Surf / 快手）已由分发渠道
     * {@code wanban-apps/webapps.json} 在线下发，宿主既不内置它们的站点配置，
     * 也不再默认收藏它们的 id——用户在市场里自己收藏后才进收藏区。
     *
     * <p>C-01：收藏存字符串 id 逗号串（如 {@code tv.wanban.web.rhythm-tv}），
     * 内测期不做老版本 int 收藏串的迁移。
     */
    static final String[] DEFAULT_FAVORITES = {
            WebGameModule.RHYTHM_TV_ID,
    };

    private final List<String> favorites = new ArrayList<String>();
    private final LinkedHashSet<String> favoriteSet = new LinkedHashSet<String>();

    /*
     * v4（C 板）：分类不再作为筛选维度（chips 已取消），只用来出卡片左上角的角标。
     */
    static final int KIND_BUILTIN = 0, KIND_FC = 1, KIND_WEB = 2, KIND_NES = 3, KIND_BOARD = 4, KIND_APP = 5;
    static final String[] KIND_TITLES = {"内置", "FC 经典", "网页", "NES", "棋牌", "小应用"};

    private int tab = TAB_MINE;
    private boolean tabFocused;
    private int card;
    private String[] mineIds = new String[0];
    private String[] marketIds = new String[0];
    private String[] readyIds = new String[0];

    public HallModel() {
        resetFavorites();
    }

    /**
     * @param stored 形如 {@code "tv.wanban.web.dino,tv.wanban.web.surf"}；null 表示首次使用，
     *               回落到默认收藏。清单可能晚于构造才到（FC / 小应用异步拉取），所以这里只做
     *               语法校验、不查注册表；不在注册表里的 id 由展示层的 available 过滤。
     */
    public HallModel(String stored) {
        if (stored == null) {
            resetFavorites();
            return;
        }
        if (stored.isEmpty()) return; // 用户清空过收藏，尊重为空
        for (String part : stored.split(",")) {
            String id = part.trim();
            if (isKnownGame(id)) addFavorite(id);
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

    public void setTab(int next) {
        tab = Math.max(0, Math.min(TAB_COUNT - 1, next));
        card = 0;
    }

    boolean tabFocused() { return tabFocused; }

    void setTabFocused(boolean focused) { tabFocused = focused; }

    public int cardIndex() { return card; }

    public void setCardIndex(int index) { card = Math.max(0, index); }

    public void setMineIds(String[] ids) { mineIds = ids == null ? new String[0] : ids; }

    void setMarketIds(String[] ids) { marketIds = ids == null ? new String[0] : ids; }

    void setReadyIds(String[] ids) { readyIds = ids == null ? new String[0] : ids; }

    String[] mineIds() { return mineIds; }

    String[] marketIds() { return marketIds; }

    /** 当前 Tab 真正要画的卡片 id（设置页返回空数组；v4 取消分类筛选）。 */
    String[] ids() {
        if (tab == TAB_SETTINGS) return EMPTY;
        return tab == TAB_MINE ? mineIds : marketIds;
    }

    /**
     * 分类归属：改按注册元数据的 {@link GameMetadata#kind}（C-01：不再看数字号段）。
     * 未注册的 id 归入「内置」兜底。
     */
    static int categoryOf(String gameId) {
        GameMetadata meta = GameRegistry.get().find(gameId);
        if (meta == null) return KIND_BUILTIN;
        if (GameMetadata.KIND_APP.equals(meta.kind)) return KIND_APP;
        if (GameMetadata.KIND_WEB.equals(meta.kind)) return KIND_WEB;
        if (GameMetadata.KIND_NES.equals(meta.kind)) return KIND_NES;
        if (GameMetadata.KIND_FC.equals(meta.kind)) return KIND_FC;
        return KIND_BUILTIN;
    }

    /** 卡片左上角角标文案（v4：分类只用于角标，不再用于筛选）。 */
    static String badgeText(String gameId) {
        return KIND_TITLES[categoryOf(gameId)];
    }

    /** 角标配色索引：与 {@link #categoryOf(String)} 对齐，由绘制层映射成具体颜色。 */
    static int badgeKind(String gameId) { return categoryOf(gameId); }

    /* ---------------- v4：我的游戏页内「收藏」「全部」两区几何 ---------------- */

    /** 页内是否有分区：只有「我的游戏」分收藏/全部两区，市场仍是单一网格。 */
    boolean sections() { return tab == TAB_MINE; }

    /** 某分区在 ids() 里的起始下标。 */
    int sectionStart(int section) {
        ensureSections();
        return section == SECTION_ALL ? sectionStart[1] : 0;
    }

    /** 某分区的卡片数量；收藏区可能为 0（此时整区不画）。 */
    int sectionCount(int section) {
        ensureSections();
        int total = ids().length;
        if (!sections()) return section == SECTION_ALL ? total : 0;
        return section == SECTION_ALL ? total - sectionStart[1] : sectionStart[1];
    }

    /** 收藏数量（= 全部区起点）；市场/设置页没有收藏分区，恒为 0。 */
    int favoriteCount() {
        ensureSections();
        return sections() ? sectionStart[1] : 0;
    }

    private final int[] sectionStart = new int[SECTION_COUNT];

    /** 收藏项按 order() 已置顶，这里只需数出「前多少张是收藏」；收藏一变就重算。 */
    private void ensureSections() {
        String[] ids = ids();
        int fav = 0;
        for (int i = 0; i < ids.length; i++) {
            if (!isFavorite(ids[i])) break;
            fav++;
        }
        sectionStart[0] = 0;
        sectionStart[1] = fav;
    }

    /** 某张卡片属于哪个分区（市场/设置页恒为 SECTION_ALL）。 */
    int sectionOf(int index) {
        if (!sections()) return SECTION_ALL;
        ensureSections();
        return index < sectionStart[1] ? SECTION_FAVORITE : SECTION_ALL;
    }

    /** 分区标题基线（画板坐标换算后的设计 px）。 */
    static float sectionTitleY(int section) {
        return section == SECTION_ALL ? SECTION_Y_1 : SECTION_Y_0;
    }

    static String sectionTitle(int section) { return SECTION_TITLES[Math.max(0, Math.min(1, section))]; }

    /** 分区第一行卡片的 top：收藏区恒为 CARD_TOP，全部区接在收藏区之后。 */
    float sectionTop(int section) {
        if (section == SECTION_FAVORITE) return GameCatalog.CARD_TOP;
        return allSectionTop();
    }

    /** 分区标题基线：卡片行上沿再留 SECTION_HEAD_GAP。 */
    float sectionHeaderY(int section) {
        return sectionTop(section) - GameCatalog.SECTION_HEAD_GAP;
    }

    /**
     * 全部区起点：收藏区为空时上移占位，否则接在收藏区最后一行之后。
     *
     * <p>画板里「收藏」标题 194、卡片 224，「全部」标题 501、卡片 531，
     * 正好是 224 + 253 + 54（一行卡 + 行间距），标题再由卡片顶回退 SECTION_HEAD_GAP 得到，
     * 所以这里只需按整行行距顺延，不再额外加留白。
     */
    float allSectionTop() {
        ensureSections();
        int rows = rowsOf(sectionStart[1]);
        if (rows == 0) return GameCatalog.CARD_TOP;
        return GameCatalog.CARD_TOP + rows * (GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y);
    }

    /** 收藏区占几行；收藏为空时 0 行。 */
    int favoriteRows() {
        ensureSections();
        return rowsOf(sectionStart[1]);
    }

    /** 卡片在网格里的行号：两个分区各自从整行起排，绝不跨区填空位。 */
    public int displayRow(int index) {
        int slot = Math.max(0, index);
        if (!sections()) return slot / columns();
        ensureSections();
        int fav = sectionStart[1];
        if (slot < fav) return slot / COLUMNS;
        return rowsOf(fav) + (slot - fav) / COLUMNS;
    }

    /** 卡片在所在分区里的列号。 */
    public int displayColumn(int index) {
        int slot = Math.max(0, index);
        if (!sections()) return slot % columns();
        ensureSections();
        int fav = sectionStart[1];
        return slot < fav ? slot % COLUMNS : (slot - fav) % COLUMNS;
    }

    /** 卡片在自己分区内的行号（0 起）。 */
    private int rowInSection(int index) {
        if (!sections()) return displayRow(index);
        return sectionOf(index) == SECTION_FAVORITE ? displayRow(index) : displayRow(index) - favoriteRows();
    }

    private static int rowsOf(int count) {
        return count <= 0 ? 0 : (count + COLUMNS - 1) / COLUMNS;
    }

    private static final String[] EMPTY = new String[0];

    /** 当前选中卡片的 id；越界返回 null。 */
    String selectedId() {
        String[] ids = ids();
        if (card < 0 || card >= ids.length) return null;
        return ids[card];
    }

    int cardCount() {
        /* v0.4.2：设置页改由 SettingsScreen 自管焦点，大厅这里只保留一个占位项。 */
        if (tab == TAB_SETTINGS) return 1;
        return ids().length;
    }

    int columns() { return tab == TAB_SETTINGS ? 1 : COLUMNS; }

    public boolean isFavorite(String gameId) { return gameId != null && favoriteSet.contains(gameId); }

    public List<String> favorites() { return new ArrayList<String>(favorites); }

    void resetFavorites() {
        favorites.clear();
        favoriteSet.clear();
        for (String gameId : DEFAULT_FAVORITES) addFavorite(gameId);
    }

    /**
     * C-01：收藏页只认格式合法的字符串 id（非空、不含空白与逗号）。
     *
     * <p>FC 与小应用清单是异步拉取的，构造 HallModel 时它们可能还没注册，所以这里<b>不查注册表</b>：
     * 真正的可用性过滤在展示层（{@code order(registered, favorites, available)} 的 available）。
     */
    static boolean isKnownGame(String gameId) {
        if (gameId == null || gameId.isEmpty()) return false;
        for (int i = 0; i < gameId.length(); i++) {
            char ch = gameId.charAt(i);
            if (ch == ',' || Character.isWhitespace(ch)) return false;
        }
        return true;
    }

    void addFavorite(String gameId) {
        if (!isKnownGame(gameId) || !favoriteSet.add(gameId)) return;
        favorites.add(gameId);
    }

    /** @return true = 现在已收藏，false = 刚刚取消。 */
    boolean toggleFavorite(String gameId) {
        if (!isKnownGame(gameId)) return false;
        if (favoriteSet.remove(gameId)) {
            favorites.remove(gameId);
            return false;
        }
        favorites.add(gameId);
        favoriteSet.add(gameId);
        return true;
    }

    public String persist() {
        StringBuilder out = new StringBuilder();
        for (String id : favorites) {
            if (out.length() > 0) out.append(',');
            out.append(id);
        }
        return out.toString();
    }

    /**
     * 「我的游戏」顺序：收藏在前（按收藏先后），其余按注册表顺序。
     *
     * @param registered 注册表展示顺序的全部 id
     * @param available  真正可以启动的 id（内置网页应用 + 已下载 FC + 已安装小应用）
     */
    static String[] order(List<String> registered, List<String> favorites, List<String> available) {
        LinkedHashSet<String> ids = new LinkedHashSet<String>();
        for (String id : favorites) {
            if (id != null && available.contains(id)) ids.add(id);
        }
        for (String id : registered) {
            if (id != null && available.contains(id)) ids.add(id);
        }
        return ids.toArray(new String[0]);
    }

    /* ---------- 方向键 ---------- */

    void moveLeft() {
        if (tabFocused) {
            setTab((tab + TAB_COUNT - 1) % TAB_COUNT);
            return;
        }
        if (displayColumn(card) > 0) card--;
        else if (displayRow(card) > 0 && card > 0) card--;   /* v0.2.6.4：行首向左回到上一行末 */
    }

    void moveRight() {
        if (tabFocused) {
            setTab((tab + 1) % TAB_COUNT);
            return;
        }
        if (card + 1 >= cardCount()) return;
        /* v0.2.6.4（1220 反馈 1）：取消「不跨区串行」限制，收藏最后一行右侧接「全部」首行。 */
        if (displayRow(card + 1) - displayRow(card) > 1) return;
        card++;
    }

    void moveUp() {
        if (tabFocused) return;
        int row = displayRow(card);
        if (row > 0) {
            int target = indexAtDisplay(row - 1, displayColumn(card));
            if (target >= 0) {
                card = target;
                return;
            }
        }
        tabFocused = true;
    }

    void moveDown() {
        if (tabFocused) {
            tabFocused = false;
            return;
        }
        /* v0.2.6.4（1220 反馈 1）：上下移动不再被「收藏 / 全部」两个分区隔断。 */
        int target = indexAtDisplay(displayRow(card) + 1, displayColumn(card));
        if (target >= 0) card = target;
    }

    /**
     * v0.2.6.8（1220 反馈 1，方案 A）：返回键回顶时把焦点一起收回到第一行。
     *
     * <p>老实现回顶只把滚动量清零，焦点还留在很下面那张卡上——视图回到头部了，
     * 焦点框却看不见（0.2.6.6 反馈就是这个）。这里在回顶的同时把焦点挪到整页第一行，
     * 列尽量保持原样（{@link #displayColumn(int)}）；第一行那一列若是空位
     * （分区最后一行没排满），就退回该行第一张卡，保证回顶后焦点一定落在屏幕可见范围内。
     *
     * <p>只动卡片焦点，不动 {@code tabFocused}：「焦点顶到第一行后再按 ↑ 才进 tab 区」
     * 的语义仍由 {@link #moveUp()} 独占，回顶不会把焦点送进 tab。
     */
    public void focusFirstRow() {
        if (cardCount() <= 0) {
            card = 0;
            return;
        }
        int target = indexAtDisplay(0, displayColumn(card));
        if (target < 0) target = indexAtDisplay(0, 0);
        if (target < 0) target = 0;
        card = target;
    }

    /**
     * v0.2.6.4（1220 反馈 1）：按整页显示行/列找卡，跨分区串起来。
     *
     * <p>反馈原文：遥控器只能在收藏里左右切，下不到「全部」；分区标题只是区分，
     * 不该把操作隔离开。这里统一用 displayRow/displayColumn 这套连续坐标查，
     * 于是收藏区最后一行往下就是全部区第一行。
     */
    private int indexAtDisplay(int row, int col) {
        if (row < 0 || col < 0) return -1;
        int count = cardCount();
        for (int i = 0; i < count; i++) {
            if (displayRow(i) == row && displayColumn(i) == col) return i;
        }
        return -1;
    }

    /** 分区内 (row, col) 上的卡片下标；空白位返回 -1。 */
    private int indexAt(int section, int row, int col) {
        int from = 0, to = cardCount();
        if (sections()) {
            ensureSections();
            if (section == SECTION_FAVORITE) to = sectionStart[1];
            else from = sectionStart[1];
        }
        for (int i = from; i < to; i++) {
            if (displayRow(i) == row && displayColumn(i) == col) return i;
        }
        return -1;
    }

    /** 卡片区左上角，供绘图层复用；索引越界时按 0 处理。 */
    float cardX(int index) {
        int slot = Math.max(0, index);
        return GameCatalog.CARD_LEFT + displayColumn(slot) * (GameCatalog.CARD_W + GameCatalog.CARD_GAP_X);
    }

    float cardY(int index) {
        int slot = Math.max(0, index);
        if (tab == TAB_SETTINGS)
            return GameCatalog.CARD_TOP + slot * (GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y);
        float top = sectionTop(sectionOf(slot));
        return top + rowInSection(slot) * (GameCatalog.CARD_H + GameCatalog.CARD_GAP_Y);
    }

    static float contentHeight(int count) {
        int rows = (Math.max(0, count) + COLUMNS - 1) / COLUMNS;
        if (rows == 0) return 0f;
        return GameCatalog.CARD_TOP + rows * GameCatalog.CARD_H + (rows - 1) * GameCatalog.CARD_GAP_Y;
    }

    /** 当前页的真实内容高度：分区页要把「全部」区的额外留白与标题行算进去。 */
    float contentHeight() {
        int count = cardCount();
        if (count <= 0) return 0f;
        return cardY(count - 1) + GameCatalog.CARD_H;
    }

    /** 命中测试：返回卡片索引，未命中 -1。 */
    int cardAt(float x, float y, float scroll) {
        int count = cardCount();
        if (tab == TAB_SETTINGS) return 0;
        for (int i = 0; i < count; i++) {
            float left = cardX(i), top = cardY(i) - scroll;
            if (x >= left && x <= left + GameCatalog.CARD_W
                    && y >= top && y <= top + GameCatalog.CARD_H) return i;
        }
        return -1;
    }
}
