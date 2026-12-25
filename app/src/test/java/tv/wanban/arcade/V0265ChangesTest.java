package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.core.ui.UiTokens;

/**
 * v0.2.6.5（1220 的 0.2.6.4 反馈）：
 * 1 卡片上下可跨「收藏 / 全部」自由选择；2 无图水印名下移、支持图标只画亮起的；
 * 3 顶栏去 logo、tab 拆开、随内容滚动；4 卡片管理卡弹着时返回键只关卡片；
 * 5 滚远之后第一次返回回顶部；6 电视版虚拟按键整套删除。
 * <p>只测纯数据、纯几何与源码语义断言，不依赖 Android 运行时。
 */
public class V0265ChangesTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String HALL_MODEL = "src/main/java/tv/wanban/core/hall/HallModel.java";
    private static final String GAME_CATALOG = "src/main/java/tv/wanban/core/hall/GameCatalog.java";

    private static String read(String path) {
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + path);
            if (f.exists()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到方法：" + signature, start >= 0);
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return source.substring(open, i + 1);
            }
        }
        throw new IllegalStateException("方法没有闭合：" + signature);
    }

    private static Object hall(String favorites, String[] mineIds) throws Exception {
        Class<?> c = Class.forName("tv.wanban.core.hall.HallModel");
        Object model = c.getDeclaredConstructor(String.class).newInstance(favorites);
        c.getDeclaredMethod("setMineIds", String[].class).invoke(model, (Object) mineIds);
        return model;
    }

    private static void setCard(Object hall, int index) throws Exception {
        Method m = hall.getClass().getDeclaredMethod("setCardIndex", int.class);
        m.setAccessible(true);
        m.invoke(hall, index);
    }

    private static void call(Object hall, String name) throws Exception {
        Method m = hall.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        m.invoke(hall);
    }

    private static int card(Object hall) throws Exception {
        java.lang.reflect.Field f = hall.getClass().getDeclaredField("card");
        f.setAccessible(true);
        return f.getInt(hall);
    }

    private static String[] ids(Object hall) throws Exception {
        Method m = hall.getClass().getDeclaredMethod("ids");
        m.setAccessible(true);
        return (String[]) m.invoke(hall);
    }

    private static int favoriteCount(Object hall) throws Exception {
        Method m = hall.getClass().getDeclaredMethod("favoriteCount");
        m.setAccessible(true);
        return (Integer) m.invoke(hall);
    }

    /* ---------- 反馈 1：上下不再被「收藏 / 全部」隔断 ---------- */

    @Test public void downFromFavoritesRowLandsInAllSection() throws Exception {
        /* 收藏只有 1 张（小恐龙），其余全在「全部」里。 */
        Object hall = hall("tv.wanban.web.dino",
                new String[] {"tv.wanban.web.dino", "a1", "a2", "tv.wanban.web.gamesontv"});
        int fav = favoriteCount(hall);
        assertEquals("只有一张收藏", 1, fav);
        assertTrue("全部区要有内容", ids(hall).length > fav);

        setCard(hall, 0);
        assertEquals("从收藏第一张开始", 0, card(hall));

        call(hall, "moveDown");
        assertEquals("往下必须跳出收藏，落到「全部」首卡", fav, card(hall));

        call(hall, "moveUp");
        assertEquals("再往上要能回到收藏", 0, card(hall));
    }

    @Test public void leftRightKeepsFocusInsideItsSection() throws Exception {
        /* v2（§14.1 / §14.3）：左右只在所在节内走、不跨节也不循环；跨节交给上下。 */
        Object hall = hall("tv.wanban.web.dino",
                new String[] {"tv.wanban.web.dino", "a1", "a2", "tv.wanban.web.gamesontv"});
        int fav = favoriteCount(hall);
        setCard(hall, fav - 1);
        call(hall, "moveRight");
        assertEquals("收藏末张右移不跳进「全部」", fav - 1, card(hall));
        setCard(hall, fav);
        call(hall, "moveLeft");
        assertEquals("「全部」首张左移也不回收藏", fav, card(hall));
    }

    @Test public void movementStaysInsideSectionsAndCrossesByVerticalKeys() {
        String model = read(HALL_MODEL);
        assertTrue("节内上下移动按节内行号", model.contains("rowInSection(card)"));
        assertTrue("跨节按分节序号跳转", model.contains("sectionOrdinal(s)"));
        assertTrue("跨分区查卡", model.contains("private int indexAtDisplay(int row, int col)"));
        String right = methodBody(model, "void moveRight()");
        assertTrue("右移不跨节", right.contains("card + 1 < s.start + s.count"));
        String down = methodBody(model, "void moveDown()");
        assertTrue("下行到节末才进入下一节", down.contains("si + 1 < sections().size()"));
    }

    /* ---------- 反馈 2：无图水印名下移、只画亮起的支持图标 ---------- */

    @Test public void fallbackCardShowsInitialLetterAt60() throws Exception {
        Class<?> catalog = Class.forName("tv.wanban.core.hall.GameCatalog");
        Class<?> tokens = Class.forName("tv.wanban.core.ui.UiTokens");
        float scale = tokens.getDeclaredField("BOARD_TO_DESIGN").getFloat(null);
        assertEquals("回退图标首字 60px（§14.5）", 60f * scale,
                catalog.getDeclaredField("FALLBACK_LETTER_SIZE").getFloat(null), 0.01f);
        assertFalse("v2 卡片层不再画封面水印名", read(ARCADE_VIEW).contains("drawCoverName("));
    }

    @Test public void cardLayerNoLongerDrawsBadgesOrSupportIcons() {
        String view = read(ARCADE_VIEW);
        assertFalse("v2 卡片层取消分类角标（§14.2）", view.contains("drawBadge("));
        assertFalse("v2 卡片层取消支持方式图标组", view.contains("drawSupportIcons("));
        String card = methodBody(view, "private void drawUnifiedCardAt(");
        assertTrue("卡片只画背景块 + 图标 + 名称 + 状态标记", card.contains("drawCardStatus("));
        assertTrue("名称单行省略", card.contains("fitTextTypeface("));
    }

    /* ---------- 反馈 3：顶栏去 logo、tab 顺排、随内容滚动 ---------- */

    @Test public void topBarDropsLogoAndSpacesTabs() {
        String bar = methodBody(read(ARCADE_VIEW), "private void drawTopBar(Canvas c)");
        assertFalse("左上 logo 方块必须删掉", bar.contains("TOPBAR_LOGO"));
        assertFalse("logo 里的「玩」字必须删掉", bar.contains("\"玩\""));

        String left = methodBody(read(ARCADE_VIEW), "private float navItemLeft(int tab)");
        assertTrue("tab 从首项起按字宽顺排", left.contains("TOPBAR_NAV_GAP"));
        assertTrue("按前面每项实测宽度累加", left.contains("navItemWidth(i)"));
        assertFalse("不再用固定左线挤在一起", left.contains("TOPBAR_ITEM_X_0"));
    }

    @Test public void topBarScrollsAwayWithTheList() {
        String menu = methodBody(read(ARCADE_VIEW), "private void drawMenu(Canvas c)");
        int bar = menu.indexOf("drawTopBar(c)");
        int offset = menu.indexOf("topBarOffset()");
        int scroll = menu.indexOf("translate(0f, -menuScroll)");
        assertTrue("顶栏按 topBarOffset 线性上移收起（我的 / 市场）", offset >= 0 && bar > offset);
        assertTrue("页头与网格随滚动位移", scroll > bar);
        String off = methodBody(read(ARCADE_VIEW), "private float topBarOffset()");
        assertTrue("滚过顶栏高度即完全收起", off.contains("TOPBAR_H"));
        assertTrue("内容窗口从 0 起，顶栏不再单独占窗口", methodBody(read(ARCADE_VIEW), "private float menuTop()")
                .contains("return 0f"));

        String hit = methodBody(read(ARCADE_VIEW), "private int hallTabAt(float x, float y)");
        assertTrue("顶栏滚动后命中要加回 menuScroll", hit.contains("y + menuScroll"));
    }

    @Test public void pageHeadSitsOnTheV2Baseline() {
        String view = read(ARCADE_VIEW);
        assertTrue("标题顶边按画板 132（§14.3）", view.contains("PAGE_TITLE_TOP = 132f * BOARD_TO_DESIGN"));
        assertTrue("页头分割线按画板 244", view.contains("PAGE_LINE_Y = 244f * BOARD_TO_DESIGN"));
        assertTrue("卡片首行按画板 336", read(GAME_CATALOG).contains("CARD_TOP = 336f * UiTokens.BOARD_TO_DESIGN"));
    }

    /* ---------- 反馈 4 / 5：返回键分级 ---------- */

    @Test public void backClosesCardMenuBeforeAskingToExit() {
        String view = read(ARCADE_VIEW);
        String back = methodBody(view, "boolean handleBack()");
        /* v0.2.6.7（A）：可见性判定收敛进 backLayer() 的优先级栈，分派仍留在 handleBack()。 */
        int menu = methodBody(view, "private int backLayer()").indexOf("cardMenu.visible()");
        assertTrue("卡片管理卡优先被返回键关掉", menu >= 0);
        int close = back.indexOf("cardMenu.close()");
        assertTrue("关卡片的分支排在页面级回顶之前",
                close >= 0 && back.indexOf("handleHallBack()") > close);
    }

    @Test public void backFirstScrollsTheListHomeWhenScrolledFar() {
        String hallBack = methodBody(read(ARCADE_VIEW), "private boolean handleHallBack()");
        assertTrue("滚远了先回顶部", hallBack.contains("hallScrolledAway()"));
        assertTrue("回顶部就是清空滚动量", hallBack.contains("menuScroll = 0f"));

        String away = methodBody(read(ARCADE_VIEW), "private boolean hallScrolledAway()");
        assertTrue("超过 6 行算滚远", away.contains("6f *"));
        assertTrue("顶栏被滚走也算滚远", away.contains("menuScroll >= TOPBAR_H"));
        assertTrue("设置页不参与分级", away.contains("TAB_SETTINGS"));
    }

    /* ---------- 反馈 6：电视版虚拟按键整套删除 ---------- */

    @Test public void televisionVirtualPadIsGone() {
        String view = read(ARCADE_VIEW);
        for (String gone : new String[] {"TvGamepadOverlay", "tvPadVisible(", "tvPadAvailable(",
                "tvPadKeyDown(", "tvPadMode", "tv_pad_shown"}) {
            assertFalse("电视虚拟按键整条链路必须删除，仍残留 " + gone, view.contains(gone));
        }
        assertFalse("覆盖层类文件应已删除",
                new File("app/" + SRC + "TvGamepadOverlay.java").exists()
                        || new File(SRC + "TvGamepadOverlay.java").exists());
        assertTrue("只剩手机虚拟键一套开关", view.contains("phone_pad_on"));
    }

    @Test public void pausePanelShowsNoPadCellsOnTelevision() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        dialog.setPad(true, true, true, false);
        assertTrue("电视上「虚拟按键」格空着", dialog.isEmpty(PauseDialog.CELL_PAD));
        assertTrue("按键样式格已移除", dialog.isEmpty(8));
        assertFalse("电视上点不到", dialog.cellEnabled(PauseDialog.CELL_PAD));
        assertEquals("焦点跳过空格", PauseDialog.CELL_CONTINUE, dialog.selected());

        dialog.setPad(true, true, true, true);
        assertFalse("手机上虚拟按键格在", dialog.isEmpty(PauseDialog.CELL_PAD));
        assertTrue(dialog.cellEnabled(PauseDialog.CELL_PAD));
        assertFalse("按键样式格不再出现", dialog.cellEnabled(8));
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
