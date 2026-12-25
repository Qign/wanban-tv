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
        /* v2.3（§14.3）：6 列 × 257.33 + 5 × 24 列间距 ≈ 1664；块宽 240（列内左右各 8.67），块间距 41.33。 */
        assertEquals("大厅一排六张", 6, readStaticInt(catalog, "COLUMNS"));
        assertEquals("大厅与卡片钟点必须同列数", 6, readStaticInt(hallModel, "COLUMNS"));

        float scale = readStaticFloat(Class.forName("tv.wanban.core.ui.UiTokens"), "BOARD_TO_DESIGN");
        float cellW = readStaticFloat(catalog, "CELL_W");
        float plateW = readStaticFloat(catalog, "PLATE_W");
        float left = readStaticFloat(catalog, "CARD_LEFT");
        float colGap = readStaticFloat(catalog, "COL_GAP");
        float pitch = readStaticFloat(catalog, "PITCH_X");
        float gapX = readStaticFloat(catalog, "CARD_GAP_X");
        assertEquals("列宽 257.33 = (1664 − 5×24) ÷ 6", 257.33333f * scale, cellW, 0.01f);
        assertEquals("背景块宽 240 画板 px", 240f * scale, plateW, 0.01f);
        assertEquals("列间距 24 画板 px", 24f * scale, colGap, 0.01f);
        assertEquals("6 列 + 5 列间距铺满 1664", 1664f * scale, 6f * cellW + 5f * colGap, 0.5f);
        assertEquals("列步距 = 列宽 + 列间距", cellW + colGap, pitch, 0.01f);
        assertEquals("块间距 41.33 = 24 + 8.67×2", 41.33333f * scale, gapX, 0.05f);
        assertEquals("块间距 = 列步距 − 块宽", pitch - plateW, gapX, 0.01f);
        assertEquals("左侧留白 128", 128f * scale, left, 0.5f);
        assertEquals("列内缩进 = (列宽 − 块宽) ÷ 2", (cellW - plateW) / 2f,
                readStaticFloat(catalog, "PLATE_INSET"), 0.01f);
    }

    /* ---------- 反馈 3：标签别贴着顶上，「全部」改「其余」 ---------- */

    @Test public void pageHeadAndSectionLabelsSitLower() {
        String view = read(ARCADE_VIEW);
        /* v2（§14.3）：标题顶边 132、分割线 244、第一节标题 272、第一行 336。 */
        assertTrue("标题顶边按画板 132", view.contains("PAGE_TITLE_TOP = 132f * BOARD_TO_DESIGN"));
        assertTrue("页头分割线按画板 244", view.contains("PAGE_LINE_Y = 244f * BOARD_TO_DESIGN"));
        String catalog = read(GAME_CATALOG);
        assertTrue("卡片首行按画板 336", catalog.contains("CARD_TOP = 336f * UiTokens.BOARD_TO_DESIGN"));

        String model = read(HALL_MODEL);
        assertTrue("第一节标题按画板 272", model.contains("SECTION_Y_0 = 272f * UiTokens.BOARD_TO_DESIGN"));
        assertTrue("第二节标题按画板 576", model.contains("SECTION_Y_1 = 576f * UiTokens.BOARD_TO_DESIGN"));
    }

    @Test public void secondSectionIsCalledAll() throws Exception {
        Class<?> c = Class.forName("tv.wanban.core.hall.HallModel");
        java.lang.reflect.Field titles = c.getDeclaredField("SECTION_TITLES");
        titles.setAccessible(true);
        String[] arr = (String[]) titles.get(null);
        assertEquals("收藏", arr[0]);
        assertEquals("v2 第二区「其余」改回「全部」（§14.7）", "全部", arr[1]);
        assertTrue(read(HALL_MODEL).contains("\"收藏\", \"全部\""));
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
