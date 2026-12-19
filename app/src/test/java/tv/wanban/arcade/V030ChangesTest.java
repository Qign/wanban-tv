package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 * v0.3.0 UI v4：导航文字按控件中心居中、C 板筛选 chips、Hero 让位、手机虚拟按键黄金区。
 * <p>只测纯数据、纯几何与源码语义断言（沿用 HallConsistencyTest 的读源码方式），不依赖 Android 运行时。
 */
public class V030ChangesTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = SRC + "ArcadeView.java";
    private static final String HALL_MODEL = SRC + "HallModel.java";
    private static final String GAME_CATALOG = SRC + "GameCatalog.java";
    private static final String VIRTUAL_PAD = SRC + "VirtualPadInput.java";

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

    /* ---------- 必修 bug：导航文字不再按整屏居中 ---------- */

    @Test public void navRailTitlesCenterOnButtonNotOnScreen() {
        String body = methodBody(read(ARCADE_VIEW), "void drawNavRail(Canvas c)");
        assertTrue("导航文字必须走按控件中心居中的 textCenter", body.contains("textCenter("));
        assertFalse("drawNavRail 不能再传旧的双 boolean center=true（那是按整屏 W 居中）",
                body.contains("TYPE_CAPTION, on ? PRIMARY : TEXT_MUTED, on, true"));
    }

    @Test public void textCenterMovesXByHalfTextWidth() {
        String body = methodBody(read(ARCADE_VIEW),
                "private void textCenter(Canvas c, String s, float centerX, float y, float size, int color, boolean bold)");
        assertTrue("textCenter 必须以传入中心点左移半个文字宽度",
                body.contains("centerX - p.measureText(s) / 2f"));
    }

    @Test public void wholeScreenCenterCenterHelperIsGone() {
        String source = read(ARCADE_VIEW);
        assertFalse("旧的按整屏宽度的居中实现必须消失", source.contains("(W - p.measureText(s)) / 2f"));
        assertFalse("不应再存在双 boolean 的 text 重载调用",
                source.matches("(?s).*text\\(c,[^;]*?,\\s*(?:true|false),\\s*true\\s*\\).*"));
    }

    @Test public void navRailGeometryStillMatchesHitTest() {
        String draw = methodBody(read(ARCADE_VIEW), "void drawNavRail(Canvas c)");
        String hit = methodBody(read(ARCADE_VIEW), "int hallTabAt(float x, float y)");
        for (String token : new String[] {"RAIL_TOP", "RAIL_ITEM_H", "RAIL_ITEM_GAP"}) {
            assertTrue("绘制缺 " + token, draw.contains(token));
            assertTrue("命中缺 " + token, hit.contains(token));
        }
    }

    /* ---------- C 板：筛选 chips ---------- */

    @Test public void hallModelExposesThreeFilters() throws Exception {
        Class<?> c = Class.forName("tv.wanban.arcade.HallModel");
        assertEquals(3, readStaticInt(c, "FILTER_COUNT"));
        assertEquals(0, readStaticInt(c, "FILTER_ALL"));
        assertEquals(1, readStaticInt(c, "FILTER_FAVORITE"));
        assertEquals(2, readStaticInt(c, "FILTER_READY"));
        Field titles = c.getDeclaredField("FILTER_TITLES");
        titles.setAccessible(true);
        String[] arr = (String[]) titles.get(null);
        assertEquals(3, arr.length);
        assertEquals("全部", arr[0]);
        assertEquals("收藏", arr[1]);
        assertEquals("已就绪", arr[2]);
    }

    @Test public void filterNarrowsIdsAndFavoriteFilterKeepsFavorites() throws Exception {
        Class<?> c = Class.forName("tv.wanban.arcade.HallModel");
        Object model = c.getDeclaredConstructor(String.class).newInstance("");
        c.getDeclaredMethod("setMineIds", int[].class).invoke(model, (Object) new int[] {1, 2, 3});
        Method ids = c.getDeclaredMethod("ids");
        ids.setAccessible(true);
        assertEquals("默认全部不过滤", 3, ((int[]) ids.invoke(model)).length);

        Method setFilter = c.getDeclaredMethod("setFilter", int.class);
        setFilter.setAccessible(true);
        setFilter.invoke(model, readStaticInt(c, "FILTER_FAVORITE"));
        int[] favorites = (int[]) ids.invoke(model);
        assertTrue("收藏筛选只应保留收藏项", favorites.length <= 3);
        for (int id : favorites) {
            assertTrue("收藏筛选里出现非收藏项：" + id, (Boolean) c.getDeclaredMethod("isFavorite", int.class)
                    .invoke(model, id));
        }

        setFilter.invoke(model, readStaticInt(c, "FILTER_READY"));
        assertEquals("没有就绪集合时结果应为空", 0, ((int[]) ids.invoke(model)).length);

        setFilter.invoke(model, readStaticInt(c, "FILTER_ALL"));
        assertEquals(3, ((int[]) ids.invoke(model)).length);
    }

    @Test public void switchingFilterReturnsCursorToFirstCard() throws Exception {
        Class<?> c = Class.forName("tv.wanban.arcade.HallModel");
        Object model = c.getDeclaredConstructor(String.class).newInstance("");
        c.getDeclaredMethod("setMineIds", int[].class).invoke(model, (Object) new int[] {1, 2, 3});
        c.getDeclaredMethod("setCardIndex", int.class).invoke(model, 2);
        Method setFilter = c.getDeclaredMethod("setFilter", int.class);
        setFilter.setAccessible(true);
        setFilter.invoke(model, 1);
        assertEquals("换筛选后光标回到第一张", 0, c.getDeclaredMethod("cardIndex").invoke(model));
    }

    @Test public void chipsSitAboveCardRows() throws Exception {
        String view = read(ARCADE_VIEW);
        assertTrue("chips 必须在 Hero 之上绘制", view.contains("CHIP_TOP"));
        assertTrue("chips 左边从内容区左边界起排", methodBody(view, "private float chipLeft(int index)")
                .contains("float x = CONTENT_LEFT"));
        assertTrue("chips 命中要考虑 Tab 是设置页时不可点", methodBody(view, "private int chipAt(float x, float y)")
                .contains("TAB_SETTINGS"));
    }

    @Test public void heroBandPushesCardsDown() throws Exception {
        Class<?> catalog = Class.forName("tv.wanban.arcade.GameCatalog");
        Field top = catalog.getDeclaredField("CARD_TOP");
        top.setAccessible(true);
        float cardTop = top.getFloat(null);
        Class<?> tokens = Class.forName("tv.wanban.arcade.UiTokens");
        float contentTop = tokens.getDeclaredField("CONTENT_TOP").getFloat(null);
        assertTrue("卡片行必须给 Hero 区让出空间", cardTop > contentTop);
    }

    /* ---------- I 板：手机虚拟按键黄金区 ---------- */

    @Test public void phonePadKeepsActionKeysRightAndSystemKeysUp() throws Exception {
        Class<?> pad = Class.forName("tv.wanban.arcade.VirtualPadInput");
        float startY = pad.getDeclaredField("START_Y").getFloat(null);
        float selectY = pad.getDeclaredField("SELECT_Y").getFloat(null);
        float confirmY = pad.getDeclaredField("CONFIRM_Y").getFloat(null);
        float startX = pad.getDeclaredField("START_X").getFloat(null);
        float confirmX = pad.getDeclaredField("CONFIRM_X").getFloat(null);
        float selectX = pad.getDeclaredField("SELECT_X").getFloat(null);
        assertTrue("START 必须上移到低频位", startY < confirmY);
        assertTrue("SELECT 必须上移到低频位", selectY < confirmY);
        assertTrue("A 键要比 START/SELECT 更靠右", confirmX > startX && confirmX > selectX);
    }

    @Test public void phonePadUsesTokensOnly() {
        String source = read(VIRTUAL_PAD);
        assertFalse("虚拟按键不应残留旧绿灰硬编码色值",
                source.matches("(?s).*0x[0-9a-fA-F]{8}.*"));
    }

    private static int readStaticInt(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.getInt(null);
    }
}
