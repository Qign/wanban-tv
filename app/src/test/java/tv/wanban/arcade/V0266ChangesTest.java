package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.HallModel;
import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.ui.UiTokens;

/**
 * v0.2.6.6（1220 的 0.2.6.5 反馈）：
 * 1 一路往上顶回头部 tab 时，视图要跟着回到顶部；
 * 2 去掉右侧滚动条，一行放五张；
 * 3 标题 / 分区标签不再贴着顶上，且「全部」改名「其余」；
 * 4 打包图标换成 FigCraft 的 logo.svg。
 * <p>只测纯数据、纯几何与源码语义断言，不依赖 Android 运行时。
 */
public class V0266ChangesTest {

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

    /* ---------- 反馈 1：焦点顶到头部 tab，视图一起回顶 ---------- */

    @Test public void scrollFollowsFocusBackToTheTabBar() {
        String scroll = methodBody(read(ARCADE_VIEW), "private void scrollToSelected()");
        assertTrue("焦点在 tab 时先清空滚动量", scroll.contains("hall.tabFocused()"));
        int tabBranch = scroll.indexOf("hall.tabFocused()");
        int reset = scroll.indexOf("menuScroll=0f", tabBranch);
        assertTrue("tab 分支里要把 menuScroll 归零", reset > tabBranch);
        int returnsEarly = scroll.indexOf("return;", tabBranch);
        assertTrue("归零后直接返回，不再按卡片几何纠正", returnsEarly > reset && returnsEarly < reset + 40);
    }

    /* ---------- 反馈 2：去滚动条 + 一排五张 ---------- */

    @Test public void scrollbarIsGone() {
        String view = read(ARCADE_VIEW);
        assertFalse("不再画右侧滚动条", view.contains("drawMenuScrollbar"));
    }

    @Test public void fiveCardsPerRowFillTheContentWidth() throws Exception {
        Class<?> catalog = Class.forName("tv.wanban.core.hall.GameCatalog");
        Class<?> hallModel = Class.forName("tv.wanban.core.hall.HallModel");
        assertEquals("大厅一排五张", 5, readStaticInt(catalog, "COLUMNS"));
        assertEquals("大厅与卡片钟点必须同列数", 5, readStaticInt(hallModel, "COLUMNS"));

        float scale = readStaticFloat(Class.forName("tv.wanban.core.ui.UiTokens"), "BOARD_TO_DESIGN");
        float cardW = readStaticFloat(catalog, "CARD_W");
        float gap = readStaticFloat(catalog, "CARD_GAP_X");
        float left = readStaticFloat(catalog, "CARD_LEFT");
        /* 五列铺满：128 + 5×313.6 + 4×24 = 1792，右边距仍是 128。 */
        assertEquals(1792f * scale, left + 5f * cardW + 4f * gap, 0.5f);
        assertEquals("右侧留白回到设计稿边距", 128f * scale, 1920f * scale - (left + 5f * cardW + 4f * gap), 0.5f);
    }

    /* ---------- 反馈 3：标签别贴着顶上，「全部」改「其余」 ---------- */

    @Test public void pageHeadAndSectionLabelsSitLower() {
        String view = read(ARCADE_VIEW);
        assertTrue("大标题下移到画板 120", view.contains("TOPBAR_H + 120f"));
        assertTrue("副标题跟着下移", view.contains("TOPBAR_H + 168f"));
        String catalog = read(GAME_CATALOG);
        assertTrue("卡片行随标签一起下移到画板 240", catalog.contains("UiTokens.TOPBAR_H + 240f"));

        String model = read(HALL_MODEL);
        assertTrue("收藏区标题按画板 210", model.contains("SECTION_Y_0 = 210f * UiTokens.BOARD_TO_DESIGN"));
        assertTrue("其余区标题按画板 517", model.contains("SECTION_Y_1 = 517f * UiTokens.BOARD_TO_DESIGN"));
    }

    @Test public void secondSectionIsCalledTheRest() throws Exception {
        Class<?> c = Class.forName("tv.wanban.core.hall.HallModel");
        java.lang.reflect.Field titles = c.getDeclaredField("SECTION_TITLES");
        titles.setAccessible(true);
        String[] arr = (String[]) titles.get(null);
        assertEquals("收藏", arr[0]);
        assertEquals("其余", arr[1]);
        assertFalse("不再出现「全部」这种含糊叫法", read(HALL_MODEL).contains("\"收藏\", \"全部\""));
    }

    /* ---------- 反馈 4：打包图标换成 FigCraft 的 logo.svg ---------- */

    @Test public void launcherIconsComeFromTheFigCraftLogo() {
        String res = null;
        for (String base : new String[] {"app/src/main/res/", "src/main/res/"}) {
            if (new File(base).isDirectory()) { res = base; break; }
        }
        assertTrue("找不到 res 目录", res != null);
        String[] densities = {"mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi"};
        for (String density : densities) {
            File icon = new File(res + density + "/ic_launcher.png");
            assertTrue("缺图标：" + icon.getPath(), icon.isFile());
            assertTrue("图标不能是空文件：" + icon.getPath(), icon.length() > 512);
        }
        assertTrue("桌面/电视启动器图标走 mipmap",
                read("src/main/AndroidManifest.xml").contains("android:icon=\"@mipmap/ic_launcher\""));
    }

    private static int readStaticInt(Class<?> c, String name) throws Exception {
        java.lang.reflect.Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(null);
    }

    private static float readStaticFloat(Class<?> c, String name) throws Exception {
        java.lang.reflect.Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.getFloat(null);
    }
}
