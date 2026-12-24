package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.input.VirtualPadInput;
import tv.wanban.core.ui.UiTokens;

/**
 * v0.2.6.4 UI v4（C 板）：顶部横向导航、收藏/全部两分区、322×253 紧凑卡、
 * 分类角标、无封面水印名、右下支持方式图标组，以及手机虚拟按键黄金区。
 * <p>只测纯数据、纯几何与源码语义断言，不依赖 Android 运行时。
 */
public class V030ChangesTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String HALL_MODEL = "src/main/java/tv/wanban/core/hall/HallModel.java";
    private static final String GAME_CATALOG = "src/main/java/tv/wanban/core/hall/GameCatalog.java";
    private static final String VIRTUAL_PAD = "src/main/java/tv/wanban/core/input/VirtualPadInput.java";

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

    /* ---------- 顶部横向导航取代左侧 rail ---------- */

    @Test public void leftRailIsReplacedByTopBar() {
        String source = read(ARCADE_VIEW);
        assertFalse("左侧竖排 rail 绘制必须整体移除", source.contains("private void drawNavRail("));
        String bar = methodBody(source, "private void drawTopBar(Canvas c)");
        for (String token : new String[] {"TOPBAR_H", "TOPBAR_BRAND_X", "TOPBAR_UNDERLINE"}) {
            assertTrue("顶部导航绘制缺 " + token, bar.contains(token));
        }
        /* v0.2.6.4（1220 反馈 3）：左侧 logo 方块去掉，顶栏只留品牌字与三项 tab。 */
        assertFalse("顶栏不得再画左侧 logo 方块", bar.contains("TOPBAR_LOGO_X"));
        assertTrue("导航项文案必须走 HallModel.title", bar.contains("HallModel.title(i)"));
    }

    @Test public void topBarScrollsWithContentInsteadOfPinning() {
        String source = read(ARCADE_VIEW);
        String menu = methodBody(source, "private void drawMenu(Canvas c)");
        /* v0.2.6.4（1220 反馈 3）：顶栏画在 translate(0,-menuScroll) 之后，跟着内容一起滚走。 */
        int translate = menu.indexOf("translate(0f, -menuScroll)");
        int bar = menu.indexOf("drawTopBar(c)");
        assertTrue("顶栏必须在滚动位移之后绘制", translate >= 0 && bar > translate);
        String top = methodBody(source, "private float menuTop()");
        assertTrue("滚动窗口上沿必须回到 0", top.contains("return 0f"));
        String hit = methodBody(source, "int hallTabAt(float x, float y)");
        assertTrue("命中判定要跟着滚动位移", hit.contains("menuScroll"));
    }

    @Test public void topBarHitTestMatchesDrawGeometry() {
        String source = read(ARCADE_VIEW);
        String hit = methodBody(source, "int hallTabAt(float x, float y)");
        assertTrue("命中必须先卡在导航栏高度内", hit.contains("TOPBAR_H"));
        assertTrue("命中宽度按实际文字量算", hit.contains("navItemWidth("));
        assertTrue("命中起点与绘制一致", hit.contains("navItemLeft("));
        assertTrue("命中要留出触摸余量", hit.contains("TOPBAR_HIT_PAD"));
        assertFalse("命中不得再引用旧 rail 坐标", hit.contains("RAIL_"));
    }

    @Test public void drawMenuUsesTopBarAndSections() {
        String menu = methodBody(read(ARCADE_VIEW), "private void drawMenu(Canvas c)");
        assertTrue("大厅绘制要走顶部导航", menu.contains("drawTopBar(c)"));
        assertTrue("我的游戏页要画两个分区", menu.contains("drawSections(c)"));
        assertTrue("市场页保留单独网格", menu.contains("drawMarketGrid(c)"));
        assertTrue("页面标题跟随导航", menu.contains("drawPageHead(c)"));
        assertFalse("旧 Hero 区必须移除", menu.contains("drawHeroBand"));
        assertFalse("旧 rail 必须移除", menu.contains("drawNavRail"));
    }

    @Test public void lobbyHeaderHasNoPinnedContinueBar() {
        String menu = methodBody(read(ARCADE_VIEW), "private void drawMenu(Canvas c)");
        assertFalse("头部不得再有置顶继续游戏条", menu.contains("继续游戏"));
    }

    /* ---------- 收藏 / 全部 两分区 ---------- */

    @Test public void hallModelExposesTwoSections() throws Exception {
        Class<?> c = Class.forName("tv.wanban.core.hall.HallModel");
        assertEquals(2, readStaticInt(c, "SECTION_COUNT"));
        assertEquals(0, readStaticInt(c, "SECTION_FAVORITE"));
        assertEquals(1, readStaticInt(c, "SECTION_ALL"));
        Field titles = c.getDeclaredField("SECTION_TITLES");
        titles.setAccessible(true);
        String[] arr = (String[]) titles.get(null);
        assertEquals("收藏", arr[0]);
        /* v0.2.6.6（1220 反馈 3）：第二区「全部」改名为「其余」。 */
        assertEquals("其余", arr[1]);
    }

    @Test public void favoritesComeFirstAndSectionsPartitionThem() throws Exception {
        Class<?> c = Class.forName("tv.wanban.core.hall.HallModel");
        /* 0.5.0.4 起默认收藏只剩内置离线 22 号，这里显式给两条收藏（用户自己收藏过的 id 串）。 */
        Object model = c.getDeclaredConstructor(String.class).newInstance(
                "tv.wanban.web.dino,tv.wanban.web.gamesontv");
        c.getDeclaredMethod("setMineIds", String[].class).invoke(model, (Object) new String[] {"tv.wanban.web.dino", "tv.wanban.web.gamesontv", "a1", "a2"});

        Method ids = c.getDeclaredMethod("ids");
        ids.setAccessible(true);
        String[] all = (String[]) ids.invoke(model);
        assertEquals(4, all.length);

        Method fav = c.getDeclaredMethod("favoriteCount");
        fav.setAccessible(true);
        int favCount = (Integer) fav.invoke(model);
        assertEquals("前置的收藏数量", 2, favCount);

        Method sectionOf = c.getDeclaredMethod("sectionOf", int.class);
        sectionOf.setAccessible(true);
        assertEquals("前两张属于收藏区", 0, sectionOf.invoke(model, 0));
        assertEquals(0, sectionOf.invoke(model, 1));
        assertEquals("第三张进入全部区", 1, sectionOf.invoke(model, 2));

        Method sectionCount = c.getDeclaredMethod("sectionCount", int.class);
        sectionCount.setAccessible(true);
        assertEquals("收藏区数量", favCount, sectionCount.invoke(model, 0));
        assertEquals("全部区只放除收藏外的其余游戏", 4 - favCount, sectionCount.invoke(model, 1));
        assertEquals("两区数量之和等于总数", 4,
                (Integer) sectionCount.invoke(model, 0) + (Integer) sectionCount.invoke(model, 1));

        /* 收藏没有置顶时不算收藏区，避免把夹在中间的收藏误算成前缀 */
        c.getDeclaredMethod("setMineIds", String[].class).invoke(model, (Object) new String[] {"a1", "tv.wanban.web.dino", "tv.wanban.web.gamesontv", "a2"});
        assertEquals("收藏必须前置才算收藏区", 0, fav.invoke(model));
    }

    @Test public void sectionHeaderYFollowsDesignBoards() throws Exception {
        String model = read(HALL_MODEL);
        /* v0.2.6.6（1220 反馈 3）：分区标题整块下移 16 画板 px，194 → 210、501 → 517。 */
        assertTrue("收藏区标题基线按画板 210", model.contains("SECTION_Y_0 = 210f * UiTokens.BOARD_TO_DESIGN"));
        assertTrue("其余区标题基线按画板 517", model.contains("SECTION_Y_1 = 517f * UiTokens.BOARD_TO_DESIGN"));

        Class<?> c = Class.forName("tv.wanban.core.hall.HallModel");
        Object hall = c.getDeclaredConstructor(String.class).newInstance(
                "tv.wanban.web.dino,tv.wanban.web.gamesontv");
        c.getDeclaredMethod("setMineIds", String[].class).invoke(hall, (Object) new String[] {"tv.wanban.web.dino", "tv.wanban.web.gamesontv", "a1", "a2"});

        Method headerY = c.getDeclaredMethod("sectionHeaderY", int.class);
        headerY.setAccessible(true);
        float favY = (Float) headerY.invoke(hall, 0);
        float restY = (Float) headerY.invoke(hall, 1);
        assertTrue("两个分区标题必须上下分离", restY > favY);

        /* 收藏两枚只占一行，两区标题与卡片顶必须精确落在画板 210 / 517 / 547，
         * 再加上 v0.2.6.4 顶栏画进滚动内容后整体下移的一个 TOPBAR_H。 */
        Class<?> tokens = Class.forName("tv.wanban.core.ui.UiTokens");
        float scale = tokens.getDeclaredField("BOARD_TO_DESIGN").getFloat(null);
        float bar = tokens.getDeclaredField("TOPBAR_H").getFloat(null);
        assertEquals(210f * scale + bar, favY, 0.5f);
        assertEquals(517f * scale + bar, restY, 0.5f);

        Method cardY = c.getDeclaredMethod("cardY", int.class);
        cardY.setAccessible(true);
        float firstFavCard = (Float) cardY.invoke(hall, 0);
        assertTrue("收藏区卡片在收藏标题之下", firstFavCard > favY);
        float firstAllCard = (Float) cardY.invoke(hall, favCount(c, hall));
        assertTrue("其余区卡片在其余标题之下", firstAllCard > restY);
        assertEquals("其余区卡片顶应等于画板 547 加顶栏高度", 547f * scale + bar, firstAllCard, 0.5f);
    }

    private static int favCount(Class<?> c, Object hall) throws Exception {
        Method fav = c.getDeclaredMethod("favoriteCount");
        fav.setAccessible(true);
        return (Integer) fav.invoke(hall);
    }

    /* ---------- v4 紧凑卡片 ---------- */

    @Test public void cardGeometryMatchesV4Spec() throws Exception {
        Class<?> catalog = Class.forName("tv.wanban.core.hall.GameCatalog");
        float scale = readStaticFloat(Class.forName("tv.wanban.core.ui.UiTokens"), "BOARD_TO_DESIGN");
        assertEquals(5, readStaticInt(catalog, "COLUMNS"));
        /* v0.2.6.6（1220 反馈 2）：五列后卡宽由内容区反算，(1920 − 128×2 − 24×4) ÷ 5 = 313.6 画板 px。 */
        assertEquals(313.6f * scale, readStaticFloat(catalog, "CARD_W"), 0.01f);
        assertEquals(253f * scale, readStaticFloat(catalog, "CARD_H"), 0.01f);
        assertEquals(297.6f * scale, readStaticFloat(catalog, "COVER_W"), 0.01f);
        assertEquals(172f * scale, readStaticFloat(catalog, "COVER_H"), 0.01f);
        assertEquals(24f * scale, readStaticFloat(catalog, "CARD_GAP_X"), 0.01f);
        /* v0.2.6.6：封面宽度改为「卡宽 − 两倍内边距」，不再写死 306，比例随五列微调。 */
        assertEquals(readStaticFloat(catalog, "CARD_W") - 2f * readStaticFloat(catalog, "CARD_PAD"),
                readStaticFloat(catalog, "COVER_W"), 0.01f);
        assertTrue("封面仍是宽屏比例",
                readStaticFloat(catalog, "COVER_W") / readStaticFloat(catalog, "COVER_H") > 1.6f);
    }

    @Test public void cardDrawsBadgeCoverNameAndSupportIcons() {
        String card = methodBody(read(ARCADE_VIEW), "private void drawHallCard(Canvas c, int index, String gameId)");
        assertTrue("卡片必须画分类角标", card.contains("drawBadge("));
        assertTrue("无封面要写完整游戏名水印", card.contains("drawCoverName("));
        assertTrue("右下角叠支持方式图标组", card.contains("drawSupportIcons("));
        assertFalse("卡片不得再出现旧单字图标占位", card.contains("meta.icon"));
        assertFalse("卡片不得再画收藏星号", card.contains("★"));
        assertFalse("卡片不得再写遥控器/手柄等文字说明", card.contains("遥控器"));
    }

    @Test public void supportIconsKeepFixedOrderAndOnlyDrawLitOnes() {
        String icons = methodBody(read(ARCADE_VIEW),
                "private void drawSupportIcons(Canvas c, int mask, float right, float bottom)");
        int remote = icons.indexOf("GameCatalog.REMOTE");
        int gamepad = icons.indexOf("GameCatalog.GAMEPAD");
        int keyboard = icons.indexOf("GameCatalog.KEYBOARD");
        int mouse = icons.indexOf("GameCatalog.MOUSE");
        assertTrue("图标顺序固定为 遥控器 → 手柄 → 键盘 → 鼠标",
                remote >= 0 && remote < gamepad && gamepad < keyboard && keyboard < mouse);
        /* v0.2.6.4（1220 反馈 2）：不支持的方式直接不画，只显示亮起来的图标。 */
        assertTrue("只统计亮起数量", icons.contains("lit"));
        assertTrue("逐个跳过未支持项", icons.contains("(mask & kinds[i]) == 0"));
        assertFalse("不再画灰态占位", icons.contains("drawSupportIcon(c, kinds[i], x, y, DEVICE_ICON, false)"));
        String one = methodBody(read(ARCADE_VIEW),
                "private void drawSupportIcon(Canvas c, int kind, float x, float y, float size, boolean on)");
        assertTrue("支持态用主色", one.contains("PRIMARY"));
        assertTrue("不支持态用灰态", one.contains("5F6A7D"));
    }

    @Test public void chipsAreGone() {
        String source = read(ARCADE_VIEW);
        for (String gone : new String[] {"CHIP_TOP", "chipAt(", "chipWidth(", "drawFilterChips", "HallModel.FILTER_COUNT"}) {
            assertFalse("v4 已取消分类 chips，仍残留 " + gone, source.contains(gone));
        }
        assertTrue("分类只用于卡片角标", read(HALL_MODEL).contains("角标"));
        assertTrue("GameCatalog 仍保留列几何", read(GAME_CATALOG).contains("COLUMNS"));
    }

    /* ---------- I 板：手机虚拟按键黄金区 ---------- */

    @Test public void phonePadKeepsActionKeysRightAndSystemKeysUp() throws Exception {
        /* v0.4：坐标不再是静态常量，先按 1280x720 横屏布局再读实例字段。 */
        VirtualPadInput pad = new VirtualPadInput();
        pad.updateLayout(1280, 720, 2f, 0, 0, 0, 0);
        float startY = readFloat(pad, "startY");
        float selectY = readFloat(pad, "selectY");
        float confirmY = readFloat(pad, "confirmY");
        float startX = readFloat(pad, "startX");
        float confirmX = readFloat(pad, "confirmX");
        float selectX = readFloat(pad, "selectX");
        assertTrue("START 必须上移到低频位", startY < confirmY);
        assertTrue("SELECT 必须上移到低频位", selectY < confirmY);
        /* 新布局 A / START 都贴右 inset：半径 62 > 40，圆心反而更靠左，比较的是右缘。 */
        float confirmR = readFloat(pad, "confirmR");
        float startR = readFloat(pad, "startR");
        float selectR = readFloat(pad, "selectR");
        assertTrue("A 键右缘至少要贴齐 START 右缘（同为屏幕右 inset）",
                confirmX + confirmR >= startX + startR
                        && confirmX + confirmR > selectX + selectR);
        assertTrue("A 键在上方低频键的下方", confirmY > startY && confirmY > selectY);
    }

    private static float readFloat(Object target, String name) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.getFloat(target);
    }

    @Test public void phonePadUsesTokensOnly() {
        String source = read(VIRTUAL_PAD);
        assertFalse("虚拟按键不应残留硬编码色值", source.matches("(?s).*0x[0-9a-fA-F]{8}.*"));
    }

    private static int readStaticInt(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(null);
    }

    private static float readStaticFloat(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.getFloat(null);
    }

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }
}
