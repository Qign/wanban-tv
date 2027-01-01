package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.hall.MarketLayout;
import tv.wanban.core.ui.UiTokens;

/**
 * v2 完整稿（01_TV_v2 / 规范 v2.2 §14）：语义化 Design Token、统一图标卡 6 列栅格、
 * 市场页分节（全部 / 单源 / 页签）、顶栏随滚动收起。
 * <p>只测纯数据与纯几何，不依赖 Android 运行时。
 */
public class V220ChangesTest {

    /* ---------------- Token 体系（只改一处全局生效） ---------------- */

    @Test public void colorsAreRoleTokensWithV22Values() {
        assertEquals(0xFF0A0C11, UiTokens.Colors.BG_BASE);
        assertEquals(0xFF161A23, UiTokens.Colors.BG_SURFACE);
        assertEquals(0xFF1E2431, UiTokens.Colors.BG_ELEVATED);
        assertEquals(0xFF6E7CFF, UiTokens.Colors.BRAND_PRIMARY);
        assertEquals(0xFFFFC46B, UiTokens.Colors.BRAND_ACCENT);
        assertEquals(0xFFF4F6FA, UiTokens.Colors.TEXT_PRIMARY);
        assertEquals(0xFFC3CBDB, UiTokens.Colors.TEXT_SECONDARY);
        assertEquals(0xFF8A94A6, UiTokens.Colors.TEXT_TERTIARY);
        assertEquals(0xFF5F6A7D, UiTokens.Colors.TEXT_MUTED);
        assertEquals(0xFFFF5A5A, UiTokens.Colors.STATUS_NOTIFY);
        assertEquals("回退色板 8 对（深/亮各 8）", 8, UiTokens.Colors.FALLBACK_PLATE.length);
        assertEquals(8, UiTokens.Colors.FALLBACK_ICON.length);
    }

    @Test public void legacyAliasesPointAtTheNewTokens() {
        assertEquals(UiTokens.Colors.BG_ELEVATED, UiTokens.SURFACE_ELEVATED);
        assertEquals(UiTokens.Colors.TEXT_PRIMARY, UiTokens.TEXT_PRIMARY);
        assertEquals(UiTokens.Colors.TEXT_SECONDARY, UiTokens.TEXT_SECONDARY);
        assertEquals(UiTokens.Colors.TEXT_MUTED, UiTokens.TEXT_MUTED);
        assertEquals(UiTokens.Colors.BRAND_PRIMARY, UiTokens.PRIMARY);
        assertEquals(UiTokens.Colors.BG_FOCUS, UiTokens.FOCUS_SURFACE);
        assertEquals("v2 焦点描边 4px（§3.3）", 4f * UiTokens.BOARD_TO_DESIGN, UiTokens.FOCUS_STROKE, 0.0001f);
    }

    @Test public void typeScaleHasFifteenSemanticTokens() {
        assertEquals(15, UiTokens.Type.ALL.length);
        assertEquals(15, UiTokens.Type.NAMES.length);
        for (int i = 0; i < UiTokens.Type.ALL.length; i++) {
            UiTokens.TypeToken t = UiTokens.Type.ALL[i];
            assertTrue("TV 字号下限 24px（§2.3）：" + UiTokens.Type.NAMES[i], t.sizePx >= 24f);
            assertTrue("行高不低于字号：" + UiTokens.Type.NAMES[i], t.lineHeightPx >= t.sizePx);
            assertTrue("字重在 400–700 之间", t.weight >= 400 && t.weight <= 700);
        }
        assertEquals(64f, UiTokens.Type.TV_DISPLAY_M.sizePx, 0.01f);
        assertEquals(80f, UiTokens.Type.TV_DISPLAY_M.lineHeightPx, 0.01f);
        assertEquals(28f, UiTokens.Type.TV_TITLE_S.sizePx, 0.01f);
        assertEquals(40f, UiTokens.Type.TV_TITLE_S.lineHeightPx, 0.01f);
        assertEquals(24f, UiTokens.Type.TV_BODY_S.sizePx, 0.01f);
    }

    @Test public void changingOneTokenChangesEveryConsumer() {
        /* 引用方全部走同一 token：改 TV_BODY_S 的字号，市场副标题 / 时钟 / 搜索按钮跟着变。 */
        String view = read("src/main/java/tv/wanban/core/hall/ArcadeView.java");
        assertTrue("时钟走 CLOCK_TYPE = TV_TITLE_M（0.5.2.7 加大）", view.contains("CLOCK_TYPE = UiTokens.Type.TV_TITLE_M"));
        assertTrue("副标题走语义字阶", view.contains("PAGE_SUB_TYPE"));
        assertTrue("搜索按钮走语义字阶", view.contains("SEARCH_BTN_TYPE"));
        assertFalse("顶栏不再裸写 19sp 字号", view.contains("setTextSize(SP_BODY)"));
    }

    /* ---------------- 市场页分节（§14.1 / §14.10 / §14.12） ---------------- */

    private static MarketLayout.Entry e(String id, String type, boolean app) {
        return new MarketLayout.Entry(id, "src", type, app);
    }

    @Test public void allSourceSplitsAppsThenGameCategories() {
        List<MarketLayout.Entry> entries = new ArrayList<MarketLayout.Entry>();
        entries.add(e("app1", "app", true));
        entries.add(e("app2", "app", true));
        entries.add(e("game1", "game", false));
        entries.add(e("fc.contra", "ACT", false));
        MarketLayout.Plan plan = MarketLayout.buildAll(entries);
        assertEquals("应用:2,动作:1,未分类:1", MarketLayout.describe(plan));
        assertEquals("app1", plan.ids[0]);
        assertEquals("fc.contra", plan.ids[2]);
        assertEquals("game1", plan.ids[3]);
    }

    @Test public void allSourceOmitsEmptySections() {
        List<MarketLayout.Entry> entries = new ArrayList<MarketLayout.Entry>();
        entries.add(e("game1", "game", false));
        MarketLayout.Plan plan = MarketLayout.buildAll(entries);
        assertEquals("未分类:1", MarketLayout.describe(plan));
    }

    @Test public void singleFcSourceGroupsByChineseCategoryInFixedOrder() {
        List<MarketLayout.Entry> entries = new ArrayList<MarketLayout.Entry>();
        entries.add(e("fc.contra", "ACT", false));
        entries.add(e("fc.flying", "STG", false));
        entries.add(e("fc.mario", "ACT", false));
        entries.add(e("fc.unknown", "ZZZ", false));
        MarketLayout.Plan plan = MarketLayout.buildSingle(entries, "FC 经典", null, 0);
        assertEquals("动作:2,射击:1,未分类:1", MarketLayout.describe(plan));
        assertEquals("动作", MarketLayout.categoryLabel("ACT"));
        assertEquals("动作角色扮演", MarketLayout.categoryLabel("ARPG"));
        assertEquals("棋牌", MarketLayout.categoryLabel("TAB"));
        assertEquals(3, plan.sections());
        /* 未知 type 归末节「其他」 */
        assertEquals("fc.unknown", plan.ids[plan.ids.length - 1]);
    }

    @Test public void singleSourceWithoutCategoriesIsFlatTitledBySourceName() {
        List<MarketLayout.Entry> entries = new ArrayList<MarketLayout.Entry>();
        entries.add(e("app1", "game", false));
        entries.add(e("app2", "game", false));
        MarketLayout.Plan plan = MarketLayout.buildSingle(entries, "玩伴小应用", null, 0);
        assertEquals("玩伴小应用:2", MarketLayout.describe(plan));
        assertEquals(null, MarketLayout.categoryLabel("game"));
        assertEquals(null, MarketLayout.categoryLabel("app"));
    }

    @Test public void customSourceTabsDriveContentAndSplit() {
        List<MarketLayout.Entry> entries = new ArrayList<MarketLayout.Entry>();
        entries.add(e("fc.contra", "ACT", false));
        entries.add(e("fc.flying", "STG", false));
        entries.add(e("fc.mario", "ACT", false));
        MarketLayout.Tab[] tabs = {
                new MarketLayout.Tab("全部", "type", null),
                new MarketLayout.Tab("经典1", "", new String[] {"fc.contra", "fc.mario"}),
        };
        MarketLayout.Plan all = MarketLayout.buildSingle(entries, "复古精选", tabs, 0);
        assertEquals("动作:2,射击:1", MarketLayout.describe(all));
        MarketLayout.Plan tab1 = MarketLayout.buildSingle(entries, "复古精选", tabs, 1);
        assertEquals("按 games 顺序平铺、不显示节标题", ":2", MarketLayout.describe(tab1));
        assertEquals("fc.contra", tab1.ids[0]);
        assertEquals("fc.mario", tab1.ids[1]);
    }

    /* ---------------- 分节几何（HallModel） ---------------- */

    private static Object newHall() throws Exception {
        return Class.forName("tv.wanban.core.hall.HallModel")
                .getDeclaredConstructor(String.class).newInstance("tv.wanban.web.dino");
    }

    private static void market(Object hall, String[] ids, String[] titles, int[] counts, boolean tabs) throws Exception {
        Method m = Class.forName("tv.wanban.core.hall.HallModel")
                .getDeclaredMethod("setMarketSections", String[].class, String[].class, int[].class, boolean.class);
        m.setAccessible(true);
        m.invoke(hall, ids, titles, counts, tabs);
    }

    private static void tab(Object hall, int t) throws Exception {
        Method m = Class.forName("tv.wanban.core.hall.HallModel").getDeclaredMethod("setTab", int.class);
        m.setAccessible(true);
        m.invoke(hall, t);
    }

    @Test public void twoSectionRowsSitAt336And640() throws Exception {
        Object hall = newHall();
        tab(hall, HallModel.TAB_MARKET);
        market(hall, new String[] {"a1", "a2", "g1", "g2"},
                new String[] {"应用", "游戏"}, new int[] {2, 2}, false);
        HallModel m = (HallModel) hall;
        assertEquals(2, m.sectionCount());
        HallModel.Section s0 = m.section(0), s1 = m.section(1);
        assertEquals(272f * UiTokens.BOARD_TO_DESIGN, s0.titleY, 0.01f);
        assertEquals(336f * UiTokens.BOARD_TO_DESIGN, s0.rowTop, 0.01f);
        assertEquals(576f * UiTokens.BOARD_TO_DESIGN, s1.titleY, 0.01f);
        assertEquals(640f * UiTokens.BOARD_TO_DESIGN, s1.rowTop, 0.01f);
    }

    @Test public void tabsRowPushesContentDown() throws Exception {
        Object hall = newHall();
        tab(hall, HallModel.TAB_MARKET);
        market(hall, new String[] {"g1", "g2"}, new String[] {"动作"}, new int[] {2}, true);
        HallModel m = (HallModel) hall;
        HallModel.Section s = m.section(0);
        assertEquals(352f * UiTokens.BOARD_TO_DESIGN, s.titleY, 0.01f);
        assertEquals(416f * UiTokens.BOARD_TO_DESIGN, s.rowTop, 0.01f);
        /* 平铺 + 页签行：首行 352，无标题 */
        market(hall, new String[] {"g1", "g2"}, new String[] {""}, new int[] {2}, true);
        assertEquals(352f * UiTokens.BOARD_TO_DESIGN, m.section(0).rowTop, 0.01f);
    }

    @Test public void verticalMovesCrossSectionsHorizontallyStay() throws Exception {
        Object hall = newHall();
        tab(hall, HallModel.TAB_MARKET);
        /* 应用 2 张 + 游戏 8 张（两行：6 + 2） */
        String[] ids = {"a1", "a2", "g1", "g2", "g3", "g4", "g5", "g6", "g7", "g8"};
        market(hall, ids, new String[] {"应用", "游戏"}, new int[] {2, 8}, false);
        HallModel m = (HallModel) hall;
        Class<?> c = HallModel.class;
        Method down = c.getDeclaredMethod("moveDown"); down.setAccessible(true);
        Method up = c.getDeclaredMethod("moveUp"); up.setAccessible(true);
        Method right = c.getDeclaredMethod("moveRight"); right.setAccessible(true);

        m.setCardIndex(0);
        right.invoke(m);
        assertEquals("应用节内右移", 1, m.cardIndex());
        right.invoke(m);
        assertEquals("应用节末不再右移出节", 1, m.cardIndex());

        down.invoke(m);
        assertEquals("应用节最后一排下移到游戏节首行同列", 3, m.cardIndex());
        up.invoke(m);
        assertEquals("游戏节首行上移回应用节末行同列", 1, m.cardIndex());

        m.setCardIndex(8);
        up.invoke(m);
        assertEquals("游戏节第二行上移到本行同列", 2, m.cardIndex());
    }

    private static String read(String path) {
        for (String base : new String[] {"", "app/"}) {
            java.io.File f = new java.io.File(base + path);
            if (f.exists()) {
                try {
                    return new String(java.nio.file.Files.readAllBytes(f.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }
}
