package tv.wanban.core.hall;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.web.WebGameModule;

/**
 * 大厅三 Tab（我的 / 市场 / 设置）的选中态、收藏数据与 v2 网格几何。
 *
 * <p>纯逻辑、不碰 Android，单测可以直接构造：Tab 切换、收藏排序、分区、
 * 方向键在「顶栏 Tab 行 + 分区网格」之间怎么走都由这里决定，
 * {@code ArcadeView} 只负责把结果画出来。
 *
 * <p>v2 完整稿（规范 §14）：统一图标卡、6 列栅格；页面可以有多节（我的 = 最近游玩 / 收藏 / 全部，
 * 市场 = 应用 / 游戏分类、单源按分类、自定义源按页签），每节独立从整行起排、各自带标题位置；
 * 几何全部按画板 px 写在 {@link GameCatalog}，本类只算「第几节、第几行、第几列」。
 */
public final class HallModel {
    public static final int TAB_MINE = 0;
    public static final int TAB_MARKET = 1;
    public static final int TAB_SETTINGS = 2;
    public static final int TAB_COUNT = 3;

    /** Only the migrated Mine page uses the adaptive grid. */
    static final int COLUMNS = GameCatalog.COLUMNS;
    private HostLayout layout;
    private HostLayout marketLayout;
    boolean newsVisible;

    /** §14.7：顶部 Tab 文案「我的 / 市场 / 设置」。 */
    private static final String[] TITLES = {"我的", "市场", "设置"};
    /** 旧左侧导航用短标签，保留同一口径。 */
    private static final String[] RAIL_TITLES = {"我的", "市场", "设置"};

    /*
     * 「我的」页分区：最近游玩（至多一行） → 收藏 → 全部（同一套 6 列栅格，收藏置顶，不显示数量）。
     */
    static final int SECTION_FAVORITE = 0, SECTION_ALL = 1, SECTION_RECENT = 2, SECTION_COUNT = 3;
    static final String[] SECTION_TITLES = {"收藏", "全部", "最近游玩"};

    /** 画板 px：第一节标题顶边 272、第一行 336（= 272 + 64）。 */
    static final float SECTION_Y_0 = 272f * UiTokens.BOARD_TO_DESIGN;
    /** 第二节标题顶边（收藏占一行时 576，与稿面 §14.3 一致）。 */
    static final float SECTION_Y_1 = 576f * UiTokens.BOARD_TO_DESIGN;
    /** 旧计数标签偏移（v2 不显示数量，保留常量供旧测试引用）。 */
    static final float SECTION_COUNT_DY = 4f * UiTokens.BOARD_TO_DESIGN;

    /** Fresh installs start with an empty personal library. */
    static final String[] DEFAULT_FAVORITES = {};

    private final List<String> favorites = new ArrayList<String>();
    private final LinkedHashSet<String> favoriteSet = new LinkedHashSet<String>();

    /* 旧角标口径（v2 卡片层不再显示角标，保留供兼容引用） */
    static final int KIND_BUILTIN = 0, KIND_FC = 1, KIND_WEB = 2, KIND_NES = 3, KIND_BOARD = 4, KIND_APP = 5;
    static final String[] KIND_TITLES = {"内置", "FC 经典", "网页", "NES", "棋牌", "小应用"};

    /** 页面的一节：标题 + 连续的 id 区间 + 已算好的坐标（Canvas 单位）。 */
    public static final class Section {
        /** 标题文案；空串表示平铺无标题（不讲节标题，行直接从 rowTop 起）。 */
        public final String title;
        /** 在 ids() 里的起始下标。 */
        public final int start;
        /** 本节卡片数。 */
        public final int count;
        /** 标题顶边（title 非空时有效）。 */
        public final float titleY;
        /** 第一行卡片顶边。 */
        public final float rowTop;
        /** 本节之前累计的行数（供 displayRow 跨节连续编号）。 */
        public final int rowBase;

        private final int columns;

        Section(int columns, String title, int start, int count, float titleY, float rowTop, int rowBase) {
            this.columns = columns;
            this.title = title == null ? "" : title;
            this.start = start;
            this.count = count;
            this.titleY = titleY;
            this.rowTop = rowTop;
            this.rowBase = rowBase;
        }

        public boolean hasTitle() { return !title.isEmpty(); }

        public int rows() { return rowsOf(count, columns); }
    }

    /** 顶栏槽位下标（视觉从左到右）：我的 0 / 市场 1 / 设置 2 / 音乐条 3 / 搜索 4。 */
    public static final int MUSIC_INDEX = TAB_COUNT;
    public static final int SEARCH_INDEX = TAB_COUNT + 1;
    /** 顶栏槽位总数（3 Tab + 音乐条 + 搜索）。 */
    public static final int TOP_SLOT_COUNT = TAB_COUNT + 2;

    private int tab = TAB_MINE;
    /** 顶栏当前获得焦点的 Tab（可与已切页面的 tab 不同，按确认键才真正切页）。 */
    private int focusedTab = TAB_MINE;
    private boolean tabFocused;
    /** 顶栏焦点是否落在右侧「搜索」按钮上（§14.1：遥控器/键盘入口）。 */
    private boolean searchFocused;
    /** v0.5.5.3：顶栏焦点是否落在「音乐条」上（有队列时槽位才可用，单击/OK 打开音乐控制面板）。 */
    private boolean musicFocused;
    /** 顶栏音乐条槽位是否可用（由大厅按当前是否有播放队列同步，无队列时左右移动跳过该槽位）。 */
    private boolean musicSlot;
    /** 市场页头「源切换」按钮是否持有焦点（仅市场 Tab）。 */
    private boolean sourceButtonFocused;
    /** 「我的」页头「直播」入口按钮是否持有焦点（仅我的 Tab，v0.5.3.2）。 */
    private boolean liveButtonFocused;
    /** 市场单源源配置声明了 tabs 时的页签行（§14.12）。 */
    private String[] sourceTabs = EMPTY;
    private int sourceTab;
    private int focusedSourceTab;
    private boolean sourceTabFocused;
    private int card;
    private String[] mineIds = new String[0];
    private String[] baseMineIds = new String[0], recentIds = new String[0];
    private boolean managing;

    int recentLimit() { return GameCatalog.columns(layout); }

    HostLayout grid() { return tab == TAB_MINE ? layout : tab == TAB_MARKET ? marketLayout : null; }
    void setMarketLayout(HostLayout value) { marketLayout=value; }
    void setLayout(HostLayout value) {
        Position before = position(0, 0);
        layout = value;
        rebuildMineSections();
        restore(before);
    }

    // Group + ID distinguishes a recent game from the same game in favorites.
    static final class Position {
        final int tab, filter, offset, index;
        final String group, id;
        final float scroll;
        Position(HallModel model, int filter, float scroll) {
            tab = model.tab;
            this.filter = filter;
            this.scroll = scroll;
            id = model.selectedId();
            index = model.card;
            Section section = model.sectionOfIndex(index);
            group = section == null ? null : section.title;
            offset = section == null ? 0 : index - section.start;
        }
    }

    Position position(int filter, float scroll) { return new Position(this, filter, scroll); }

    void restore(Position pos) {
        if (pos == null || tab != pos.tab || pos.id == null) return;
        int matchingId = -1;
        for (Section section : sections()) {
            boolean same = section.title.equals(pos.group);
            for (int i = section.start; i < section.start + section.count; i++) {
                if (!pos.id.equals(ids()[i])) continue;
                if (same) { card = i; return; }
                if (matchingId < 0) matchingId = i;
            }
            if (same && tab == TAB_MINE) {
                card = section.start + Math.min(pos.offset, section.count - 1);
                return;
            }
        }
        card = matchingId >= 0 ? matchingId : Math.max(0, Math.min(pos.index, cardCount() - 1));
    }

    int nearestVisible(float scroll) {
        HostLayout g = grid();
        if (g == null || cardCount() == 0) return card;
        int best = card;
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < cardCount(); i++) {
            float y = cardY(i) - scroll;
            if (y < 0 || y + g.cardHeight > g.height) continue;
            float d = Math.abs(cardY(i) - cardY(card)) + Math.abs(displayColumn(i) - displayColumn(card));
            if (d < distance) { distance = d; best = i; }
        }
        return best;
    }

    boolean offerMarket() {
        return grid()!=null&&(tab==TAB_MARKET&&cardCount()==0||tab == TAB_MINE && (cardCount() == 0 || (!managing && sectionCount() == 1
                && cardCount() <= 2 && cardCount() < columns())));
    }

    public void setRecentIds(String[] ids) {
        recentIds = ids == null ? new String[0] : ids.clone();
        rebuildMineSections();
    }

    public void setManaging(boolean value) { managing = value; rebuildMineSections(); }

    private String[] marketIds = new String[0];
    private String[] readyIds = new String[0];
    private List<Section> mineSections = Collections.emptyList();
    private List<Section> marketSections = Collections.emptyList();

    public HallModel() {
        resetFavorites();
    }

    /**
     * @param stored 形如 {@code "tv.wanban.web.rhythm-tv"}；null 表示首次使用回落到默认收藏，
     *               空串表示用户清空过收藏。
     */
    public HallModel(String stored) {
        if (stored == null) {
            resetFavorites();
            return;
        }
        if (stored.isEmpty()) return;
        for (String part : stored.split(",")) {
            String id = part.trim();
            if (isKnownGame(id) && !PersonalLibrary.RETIRED_H5.equals(id)) addFavorite(id);
        }
    }

    public static String title(int tab) {
        int index = Math.max(0, Math.min(TAB_COUNT - 1, tab));
        return TITLES[index];
    }

    /** 旧左侧导航栏用的短标签（现在与顶部 Tab 同文案）。 */
    static String railTitle(int tab) {
        int index = Math.max(0, Math.min(TAB_COUNT - 1, tab));
        return RAIL_TITLES[index];
    }

    int tab() { return tab; }

    public void setTab(int next) {
        tab = Math.max(0, Math.min(TAB_COUNT - 1, next));
        focusedTab = tab;
        tabFocused = false;
        card = 0;
        searchFocused = false;
        musicFocused = false;
        sourceButtonFocused = false;
        sourceTabFocused = false;
        liveButtonFocused = false;
    }

    boolean tabFocused() { return tabFocused; }

    void setTabFocused(boolean focused) {
        tabFocused = focused;
        liveButtonFocused = false;
        if (!focused) {
            searchFocused = false;
            musicFocused = false;
        } else {
            focusedTab = tab;
            searchFocused = false;
            musicFocused = false;
            sourceButtonFocused = false;
            sourceTabFocused = false;
        }
    }

    /** 顶栏获得焦点的 Tab 下标（按确认键后才写入 tab）。 */
    int focusedTab() { return focusedTab; }

    /** 市场页「源切换」按钮焦点。 */
    boolean sourceButtonFocused() { return sourceButtonFocused; }

    void setSourceButtonFocused(boolean focused) {
        sourceButtonFocused = focused && tab == TAB_MARKET;
        if (sourceButtonFocused) {
            tabFocused = false;
            searchFocused = false;
            musicFocused = false;
            sourceTabFocused = false;
            liveButtonFocused = false;
        }
    }

    /** 「我的」页头「直播」入口按钮是否持有焦点。 */
    boolean liveButtonFocused() { return liveButtonFocused; }

    void setLiveButtonFocused(boolean focused) {
        liveButtonFocused = focused && tab == TAB_MINE;
        if (liveButtonFocused) {
            tabFocused = false;
            searchFocused = false;
            musicFocused = false;
            sourceButtonFocused = false;
            sourceTabFocused = false;
        }
    }

    /** 顶栏「搜索」按钮是否持有焦点（键盘/遥控器入口）。 */
    boolean searchFocused() { return searchFocused; }

    /**
     * 顶栏行（我的 / 市场 / 设置 / 音乐条 / 搜索）：focus 下标 0..2 是 Tab，3 是音乐条，4 是搜索按钮。
     * 只移动顶栏焦点，不修改当前页面 tab；切页由 commitFocusedTab 完成。
     */
    void focusTop(int index) {
        tabFocused = true;
        sourceButtonFocused = false;
        sourceTabFocused = false;
        liveButtonFocused = false;
        if (index == MUSIC_INDEX) {
            if (!musicSlot) return;
            musicFocused = true;
            searchFocused = false;
            return;
        }
        if (index >= SEARCH_INDEX) {
            searchFocused = true;
            musicFocused = false;
            return;
        }
        searchFocused = false;
        musicFocused = false;
        focusedTab = Math.max(0, Math.min(TAB_COUNT - 1, index));
    }

    /** 确认键切到当前顶栏焦点 Tab（返回是否发生页面切换）。 */
    boolean commitFocusedTab() {
        if (!tabFocused || searchFocused || musicFocused) return false;
        int target = Math.max(0, Math.min(TAB_COUNT - 1, focusedTab));
        boolean changed = target != tab;
        setTab(target);
        return changed;
    }

    /** 顶栏音乐条是否持有焦点（仅当有播放队列）。 */
    boolean musicFocused() { return musicFocused; }

    /** 顶栏音乐条槽位是否可用（有队列才对方向键开放）。 */
    boolean musicSlotAvailable() { return musicSlot; }

    /** 大厅按当前是否有播放队列同步槽位可用性；不可用时清掉音乐焦点。 */
    void setMusicSlot(boolean available) {
        musicSlot = available;
        if (!available) musicFocused = false;
    }

    /* ---------------- 自定义源页签行（§14.12） ---------------- */

    /**
     * 更新页签行状态：labels 为空表示当前源未声明 tabs（不出页签行）。
     * 已选页签越界时回落到 0。
     */
    void setMarketTabs(String[] labels, int selected) {
        int previousFocus=focusedSourceTab;
        boolean keepFocus=sourceTabFocused;
        sourceTabs = labels == null ? EMPTY : labels;
        if (sourceTabs.length == 0) {
            sourceTab = 0;
            sourceTabFocused = false;
            return;
        }
        sourceTab = Math.max(0, Math.min(sourceTabs.length - 1, selected));
        focusedSourceTab = sourceTab;
        if(keepFocus)focusedSourceTab=Math.max(0,Math.min(sourceTabs.length-1,previousFocus));
    }

    String[] marketTabs() { return sourceTabs; }

    int sourceTab() { return sourceTabs.length == 0 ? 0 : sourceTab; }

    int focusedSourceTab() { return sourceTabs.length == 0 ? 0 : focusedSourceTab; }

    boolean sourceTabFocused() { return sourceTabFocused; }

    void setSourceTabFocused(boolean focused) {
        sourceTabFocused = focused && sourceTabs.length > 0;
        if (sourceTabFocused) {
            focusedSourceTab = sourceTab;
            tabFocused = false;
            sourceButtonFocused = false;
            liveButtonFocused = false;
            musicFocused = false;
        }
    }

    /** 只移动源页签焦点（左右方向键），不切换页签内容。 */
    void focusSourceTab(int index) {
        if (sourceTabs.length == 0) return;
        focusedSourceTab = Math.max(0, Math.min(sourceTabs.length - 1, index));
        sourceTabFocused = true;
        tabFocused = false;
        sourceButtonFocused = false;
        searchFocused = false;
        musicFocused = false;
        liveButtonFocused = false;
    }

    /** 确认切换某个页签（指针点击 / FocusModel）；返回是否变化。 */
    boolean selectSourceTab(int index) {
        if (sourceTabs.length == 0) return false;
        int next = Math.max(0, Math.min(sourceTabs.length - 1, index));
        focusedSourceTab = next;
        boolean changed = next != sourceTab;
        sourceTab = next;
        card = 0;
        tabFocused = false;
        sourceButtonFocused = false;
        musicFocused = false;
        liveButtonFocused = false;
        return changed;
    }

    public int cardIndex() { return card; }

    public void setCardIndex(int index) { card = Math.max(0, index); }

    public void setMineIds(String[] ids) {
        baseMineIds = ids == null ? new String[0] : ids;
        rebuildMineSections();
    }

    /** 兼容入口：市场只有一整片、无标题、无页签行（旧调用点与单测用）。 */
    void setMarketIds(String[] ids) {
        marketIds = ids == null ? new String[0] : ids;
        marketSections = buildSections(marketIds.length,
                new String[]{""}, new int[]{marketIds.length}, GameCatalog.ROW_TOP);
        clampCard();
    }

    /**
     * 市场页分节布局（§14.1 / §14.10 / §14.12）。
     *
     * @param ids      按展示顺序排好的全部 id（各节连续拼接）
     * @param titles   每节标题；空串 = 平铺无标题
     * @param counts   每节卡片数（各节之和 = ids.length）
     * @param tabsRow  是否有页签行（有则内容整体下移：节标题 352 / 行 416；平铺首行 352）
     */
    void setMarketSections(String[] ids, String[] titles, int[] counts, boolean tabsRow) {
        marketIds = ids == null ? new String[0] : ids;
        String[] ts = titles == null ? new String[0] : titles;
        int[] cs = counts == null ? new int[0] : counts;
        boolean anyTitle = false;
        for (String t : ts) if (t != null && !t.isEmpty()) anyTitle = true;
        float base = tabsRow ? GameCatalog.ROW_TOP_WITH_TABS
                : (anyTitle ? SECTION_Y_0 : GameCatalog.ROW_TOP);
        marketSections = buildSections(marketIds.length, ts, cs, base, marketLayout);
        // 防御：counts 和与 ids 不一致时退回平铺，避免下标越界
        int sum = 0;
        for (int c : cs) sum += Math.max(0, c);
        if (sum != marketIds.length) {
            marketSections = buildSections(marketIds.length,
                    new String[]{""}, new int[]{marketIds.length}, base, marketLayout);
        }
        if(newsVisible && marketLayout!=null) {
            float offset=marketLayout.tv?84:56;
            List<Section> shifted=new ArrayList<>();
            for(Section section:marketSections)shifted.add(new Section(section.columns,section.title,section.start,section.count,
                    section.titleY+offset,section.rowTop+offset,section.rowBase));
            marketSections=shifted;
        }
        clampCard();
    }

    private void clampCard() {
        int count = cardCount();
        if (count <= 0) card = 0;
        else if (card >= count) card = count - 1;
    }

    void setReadyIds(String[] ids) { readyIds = ids == null ? new String[0] : ids; }

    String[] mineIds() { return mineIds; }

    String[] marketIds() { return marketIds; }

    /** 当前 Tab 真正要画的卡片 id（设置页返回空数组）。 */
    String[] ids() {
        if (tab == TAB_SETTINGS) return EMPTY;
        return tab == TAB_MINE ? mineIds : marketIds;
    }

    /** 当前 Tab 的分节列表。 */
    public List<Section> sections() {
        if (tab == TAB_MINE) return mineSections;
        if (tab == TAB_MARKET) return marketSections;
        return Collections.emptyList();
    }

    /** 当前 Tab 的分节数。 */
    public int sectionCount() { return sections().size(); }

    public Section section(int index) {
        List<Section> list = sections();
        if (index < 0 || index >= list.size()) return null;
        return list.get(index);
    }

    /** 按「标题 + 数量」顺序生成分节坐标；空节（count ≤ 0）跳过。 */
    private static List<Section> buildSections(int total, String[] titles, int[] counts, float baseTop) {
        return buildSections(total, titles, counts, baseTop, null);
    }

    private static List<Section> buildSections(int total, String[] titles, int[] counts, float baseTop, HostLayout grid) {
        int cols = GameCatalog.columns(grid);
        List<Section> out = new ArrayList<Section>();
        float cursor = grid == null ? baseTop : grid.firstTitle;
        int start = 0;
        int rowBase = 0;
        int n = Math.min(titles.length, counts.length);
        for (int i = 0; i < n; i++) {
            int count = Math.max(0, counts[i]);
            String title = titles[i] == null ? "" : titles[i];
            if (count <= 0) continue;
            boolean hasTitle = !title.isEmpty();
            float titleY = cursor;
            float rowTop = hasTitle
                    ? cursor + (grid == null ? GameCatalog.SECTION_HEAD_GAP : grid.head) : cursor;
            Section s = new Section(cols, title, start, count, titleY, rowTop, rowBase);
            out.add(s);
            start += count;
            rowBase += s.rows();
            cursor = rowTop + s.rows() * (grid == null ? GameCatalog.ROW_H : grid.row)
                    + (grid == null ? GameCatalog.SECTION_TAIL_GAP : grid.tail);
        }
        if (total > 0 && out.isEmpty()) {
            out.add(new Section(cols, "", 0, total, baseTop, baseTop, 0));
        }
        return out;
    }

    private void rebuildMineSections() {
        List<String> recent = new ArrayList<>();
        if (!managing) {
            List<String> available = java.util.Arrays.asList(baseMineIds);
            for (String id : recentIds) {
                if (available.contains(id) && !recent.contains(id)) recent.add(id);
                if (recent.size() == recentLimit()) break;
            }
        }
        List<String> combined = new ArrayList<>(recent);
        Collections.addAll(combined, baseMineIds);
        mineIds = combined.toArray(new String[0]);
        int fav = favoriteCountOf(baseMineIds);
        mineSections = managing
                ? buildSections(mineIds.length, new String[]{"已安装"}, new int[]{mineIds.length}, SECTION_Y_0, layout)
                : buildSections(mineIds.length, new String[]{"最近游玩", "收藏", "全部"},
                        new int[]{recent.size(), fav, baseMineIds.length - fav}, SECTION_Y_0, layout);
        clampCard();
    }

    /**
     * 分类归属：按注册元数据的 {@link GameMetadata#kind}。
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

    /** 旧角标文案（v2 卡片不显示角标，保留供兼容引用）。 */
    static String badgeText(String gameId) {
        return KIND_TITLES[categoryOf(gameId)];
    }

    static int badgeKind(String gameId) { return categoryOf(gameId); }

    /* ---------------- 分区查询（兼容「我的」页两区口径） ---------------- */

    /** 某分区在 ids() 里的起始下标（我的：0=收藏、1=全部）。 */
    private int recentCount() { return managing ? 0 : mineIds.length - baseMineIds.length; }

    int sectionStart(int section) {
        if (tab != TAB_MINE || managing) return 0;
        if (section == SECTION_RECENT) return 0;
        return recentCount() + (section == SECTION_ALL ? favoriteCount() : 0);
    }

    int sectionCount(int section) {
        if (tab != TAB_MINE || managing) return section == SECTION_ALL ? ids().length : 0;
        if (section == SECTION_RECENT) return recentCount();
        return section == SECTION_ALL ? baseMineIds.length - favoriteCount() : favoriteCount();
    }

    /** 收藏数量（= 全部区起点）；只有「我的」页有收藏分区，其他 Tab 恒为 0。 */
    int favoriteCount() {
        return tab == TAB_MINE && !managing ? favoriteCountOf(baseMineIds) : 0;
    }

    private int favoriteCountOf(String[] ids) {
        int fav = 0;
        for (int i = 0; i < ids.length; i++) {
            if (!isFavorite(ids[i])) break;
            fav++;
        }
        return fav;
    }

    private void ensureFavoriteBoundary() {
        /* 收藏边界实时计算，无需缓存（列表长度很小）。 */
    }

    /** 某张卡片属于哪个分区（市场/设置页恒为 SECTION_ALL）。 */
    int sectionOf(int index) {
        if (tab != TAB_MINE || managing) return SECTION_ALL;
        if (index < recentCount()) return SECTION_RECENT;
        return index < recentCount() + favoriteCount() ? SECTION_FAVORITE : SECTION_ALL;
    }

    static String sectionTitle(int section) {
        return SECTION_TITLES[Math.max(0, Math.min(SECTION_TITLES.length - 1, section))];
    }

    private Section mineSection(int section) {
        List<Section> list = sections();
        if (list.isEmpty()) return null;
        for (Section item : list) if (item.title.equals(sectionTitle(section))) return item;
        return list.get(0);
    }

    /** 分区标题顶边（Canvas 单位）。 */
    static float sectionTitleY(int section) {
        return section == SECTION_ALL ? SECTION_Y_1 : SECTION_Y_0;
    }

    /** 分区第一行卡片 top。 */
    float sectionTop(int section) {
        Section s = mineSection(section);
        return s == null ? GameCatalog.CARD_TOP : s.rowTop;
    }

    /** 分区标题顶边（v2：标题坐标是顶边，不再是基线）。 */
    float sectionHeaderY(int section) {
        Section s = mineSection(section);
        return s == null ? 0f : s.titleY;
    }

    /** 全部区起点（兼容旧引用）。 */
    float allSectionTop() {
        if (mineSections.isEmpty()) return GameCatalog.CARD_TOP;
        Section last = mineSections.get(mineSections.size() - 1);
        return last.rowTop;
    }

    /** 收藏区占几行；收藏为空时 0 行。 */
    int favoriteRows() {
        int fav = favoriteCount();
        return rowsOf(fav, columns());
    }

    /**
     * 卡片在网格里的行号：跨节连续编号（收藏最后一行的下一行 = 全部第一行）。
     */
    public int displayRow(int index) {
        Section s = sectionOfIndex(Math.max(0, index));
        if (s == null) return 0;
        return s.rowBase + (Math.max(0, index) - s.start) / columns();
    }

    /** 卡片在所在行里的列号。 */
    public int displayColumn(int index) {
        Section s = sectionOfIndex(Math.max(0, index));
        if (s == null) return Math.max(0, index) % columns();
        return (Math.max(0, index) - s.start) % columns();
    }

    private Section sectionOfIndex(int index) {
        List<Section> list = sections();
        for (int i = 0; i < list.size(); i++) {
            Section s = list.get(i);
            if (index >= s.start && index < s.start + s.count) return s;
        }
        return null;
    }

    private int sectionOrdinal(Section s) {
        List<Section> list = sections();
        for (int i = 0; i < list.size(); i++) if (list.get(i) == s) return i;
        return -1;
    }

    private int rowInSection(int index) {
        Section s = sectionOfIndex(index);
        if (s == null) return 0;
        return (index - s.start) / columns();
    }

    private static int rowsOf(int count, int cols) {
        return count <= 0 ? 0 : (count + cols - 1) / cols;
    }

    private static final String[] EMPTY = new String[0];

    /** 当前选中卡片的 id；越界返回 null。 */
    String selectedId() {
        String[] ids = ids();
        if (card < 0 || card >= ids.length) return null;
        return ids[card];
    }

    int cardCount() {
        /* 设置页由 SettingsScreen 自管焦点，大厅这里只保留一个占位项。 */
        if (tab == TAB_SETTINGS) return 1;
        return ids().length;
    }

    int columns() { return tab == TAB_SETTINGS ? 1 : GameCatalog.columns(grid()); }

    public boolean isFavorite(String gameId) { return gameId != null && favoriteSet.contains(gameId); }

    public List<String> favorites() { return new ArrayList<String>(favorites); }

    void resetFavorites() {
        favorites.clear();
        favoriteSet.clear();
        for (String gameId : DEFAULT_FAVORITES) addFavorite(gameId);
    }

    /** 收藏页只认格式合法的字符串 id（非空、不含空白与逗号）。 */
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
     * 「我的」顺序：收藏在前（按收藏先后），其余按注册表顺序。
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
            if (musicFocused) {
                musicFocused = false;
                focusedTab = TAB_COUNT - 1; /* 音乐条 → 设置 */
            } else if (searchFocused) {
                searchFocused = false;
                if (musicSlot) {
                    musicFocused = true; /* 搜索 ← → 音乐条（有队列时才经过） */
                } else {
                    focusedTab = TAB_COUNT - 1; /* 搜索 → 设置（左边最后一个 Tab），只动焦点不切页 */
                }
            } else if (focusedTab == 0) {
                searchFocused = true; /* 我的 ← 回绕到搜索 */
            } else {
                focusedTab--;
            }
            return;
        }
        if (sourceButtonFocused) return; /* 源切换按钮用确认键弹列表选源 */
        if (liveButtonFocused) return; /* 直播入口按钮只用确认键进入 */
        if (sourceTabFocused) {
            int n = sourceTabs.length;
            if (n <= 0) { sourceTabFocused = false; return; }
            focusedSourceTab = (focusedSourceTab + n - 1) % n;
            return;
        }
        if (cardCount() <= 0) return;
        if (displayColumn(card) > 0) card--;
    }

    void moveRight() {
        if (tabFocused) {
            if (searchFocused) {
                searchFocused = false;
                focusedTab = 0; /* 搜索 → 我的（回绕，只动焦点） */
            } else if (musicFocused) {
                musicFocused = false;
                searchFocused = true; /* 音乐条 → 搜索 */
            } else if (focusedTab >= TAB_COUNT - 1) {
                if (musicSlot) musicFocused = true; /* 设置 → 音乐条（有队列时） */
                else searchFocused = true;
            } else {
                focusedTab++;
            }
            return;
        }
        if (sourceButtonFocused) return;
        if (liveButtonFocused) return;
        if (sourceTabFocused) {
            int n = sourceTabs.length;
            if (n <= 0) { sourceTabFocused = false; return; }
            focusedSourceTab = (focusedSourceTab + 1) % n;
            return;
        }
        if (cardCount() <= 0) return;
        Section s = sectionOfIndex(card);
        if (s == null) return;
        if (displayColumn(card) + 1 >= columns()) return;
        if (card + 1 < s.start + s.count) card++;
    }

    void moveUp() {
        if (tabFocused) return;
        if (liveButtonFocused) {
            liveButtonFocused = false;
            tabFocused = true;
            searchFocused = false;
            musicFocused = false;
            focusedTab = TAB_MINE;
            return;
        }
        if (sourceButtonFocused) {
            sourceButtonFocused = false;
            tabFocused = true;
            searchFocused = false;
            musicFocused = false;
            focusedTab = TAB_MARKET;
            return;
        }
        if (sourceTabFocused) {
            sourceTabFocused = false;
            if (tab == TAB_MARKET) sourceButtonFocused = true;
            else tabFocused = true;
            return;
        }
        if (cardCount() <= 0) { focusTop(tab); return; }
        Section s = sectionOfIndex(card);
        if (s == null) return;
        int row = rowInSection(card), col = displayColumn(card);
        if (row > 0) {
            card = s.start + (row - 1) * columns() + col;
            return;
        }
        int si = sectionOrdinal(s);
        if (si > 0) {
            Section prev = sections().get(si - 1);
            int lastRow = prev.rows() - 1;
            int inRow = prev.count - lastRow * columns();
            int target = prev.start + lastRow * columns() + Math.min(col, Math.max(0, inRow - 1));
            card = target;
            return;
        }
        /* 首节第一行再按上：市场先到源切换按钮（有自定义页签时先到页签行），
           「我的」先到页头直播入口，再按上回顶栏 Tab。 */
        if (tab == TAB_MARKET) {
            if (sourceTabs.length > 0) {
                sourceTabFocused = true;
                focusedSourceTab = sourceTab;
                tabFocused = false;
            } else {
                sourceButtonFocused = true;
                tabFocused = false;
            }
        } else if (tab == TAB_MINE) {
            liveButtonFocused = true;
            tabFocused = false;
        } else {
            tabFocused = true;
            searchFocused = false;
            musicFocused = false;
            focusedTab = tab;
        }
    }

    void moveDown() {
        if (tabFocused) {
            boolean fromMusic = musicFocused;
            boolean fromSearch = searchFocused;
            tabFocused = false;
            musicFocused = false;
            searchFocused = false;
            if (fromMusic || fromSearch) {
                /* v0.5.5.5：顶栏音乐条按 ↓ 直接落当前页网格首卡（不再被拦在上面）。
                 * v0.5.5.6：顶栏搜索选中时按 ↓ 同样落下方网格首卡，不再卡在顶栏。 */
                card = 0;
                return;
            }
            if (tab == TAB_MARKET) sourceButtonFocused = true; /* 市场 Tab 下按先落源切换按钮 */
            else if (tab == TAB_MINE) liveButtonFocused = true; /* 我的 Tab 下按先落直播入口 */
            return;
        }
        if (liveButtonFocused) {
            liveButtonFocused = false;
            card = 0;
            return;
        }
        if (sourceButtonFocused) {
            sourceButtonFocused = false;
            if (tab == TAB_MARKET && sourceTabs.length > 0) {
                sourceTabFocused = true;
                focusedSourceTab = sourceTab;
            } else {
                card = 0;
            }
            return;
        }
        if (sourceTabFocused) {
            sourceTabFocused = false;
            card = 0; /* 落到首卡 */
            return;
        }
        if (cardCount() <= 0) return;
        Section s = sectionOfIndex(card);
        if (s == null) return;
        int row = rowInSection(card), col = displayColumn(card);
        if (row + 1 < s.rows()) {
            int target = s.start + (row + 1) * columns() + col;
            card = Math.min(target, s.start + s.count - 1);
            return;
        }
        int si = sectionOrdinal(s);
        if (si >= 0 && si + 1 < sections().size()) {
            Section next = sections().get(si + 1);
            card = next.start + Math.min(col, Math.max(0, next.count - 1));
        }
    }

    /**
     * 返回键回顶：视图回页面顶部，焦点落到「当前页（Tab）的第一行」，列号尽量保持；
     * 若第一行不足该列（如首行所属分节卡数少于列号），夹紧到第一行最后一张。
     * 保证回顶后焦点框一定在可视首屏内，不再出现「画面回顶、选中还留在下面的节」。
     */
    public void focusFirstRow() {
        liveButtonFocused = false;
        musicFocused = false;
        if (cardCount() <= 0) {
            card = 0;
            return;
        }
        List<Section> list = sections();
        if (list.isEmpty()) {
            card = Math.min(Math.max(0, card), cardCount() - 1);
            return;
        }
        Section first = list.get(0);
        int col = displayColumn(card);
        int firstRowLastCol = Math.min(columns(), first.count) - 1;
        card = first.start + Math.max(0, Math.min(col, firstRowLastCol));
    }

    /** 按整页显示行/列找卡（跨节连续坐标）。 */
    private int indexAtDisplay(int row, int col) {
        if (row < 0 || col < 0) return -1;
        int count = cardCount();
        for (int i = 0; i < count; i++) {
            if (displayRow(i) == row && displayColumn(i) == col) return i;
        }
        return -1;
    }

    /** 卡片背景块左上角（Canvas 单位），供绘图层复用；索引越界时按 0 处理。 */
    float cardX(int index) {
        int slot = Math.max(0, index);
        return GameCatalog.columnX(grid(), displayColumn(slot));
    }

    float cardY(int index) {
        int slot = Math.max(0, index);
        Section s = sectionOfIndex(slot);
        if (s == null) return GameCatalog.CARD_TOP;
        return s.rowTop + (slot - s.start) / columns() * (grid() == null ? GameCatalog.ROW_H : grid().row);
    }

    static float contentHeight(int count) {
        int rows = rowsOf(Math.max(0, count), COLUMNS);
        if (rows == 0) return 0f;
        return GameCatalog.CARD_TOP + rows * GameCatalog.ROW_H;
    }

    /** 当前页的真实内容高度（含分区标题与节间留白）。 */
    float contentHeight() {
        List<Section> list = sections();
        if (list.isEmpty()) return 0f;
        Section last = list.get(list.size() - 1);
        if (grid() != null) return cardY(last.start + last.count - 1) + grid().cardHeight;
        return last.rowTop + last.rows() * GameCatalog.ROW_H;
    }

    /** 命中测试：返回卡片索引，未命中 -1（以背景块 240×136 为准）。 */
    int cardAt(float x, float y, float scroll) {
        int count = cardCount();
        if (tab == TAB_SETTINGS) return 0;
        HostLayout g = grid();
        if (g != null) {
            if (!g.inside(x, y)) return -1;
            for (Section section : sections()) {
                int row = (int) Math.floor((y + scroll - section.rowTop) / g.row);
                if (row < 0 || row >= section.rows()) continue;
                int start = section.start + row * g.columns;
                for (int i = start; i < Math.min(start + g.columns, section.start + section.count); i++)
                    if (g.card(i - start, cardY(i)).hit(x, y + scroll)) return i;
            }
            return -1;
        }
        for (int i = 0; i < count; i++) {
            float left = cardX(i), top = cardY(i) - scroll;
            if (x >= left && x <= left + GameCatalog.CARD_W
                    && y >= top && y <= top + GameCatalog.CARD_H) return i;
        }
        return -1;
    }
}
