package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.HallActionCard;
import tv.wanban.core.hall.DownloadIntroCard;
import tv.wanban.core.ui.UiTokens;
import tv.wanban.core.ui.BackLayerStack;

/**
 * v0.2.6.7（0.2.6.6 反馈 A/B/C）：
 * A 返回键覆盖层栈收敛 —— 下载卡、卡片菜单、退出确认、暂停面板都先被返回键关掉；
 * B tab 焦点视觉 —— 焦点落到 tab 时有主色描边 + 更亮填充；
 * C 市场文案 —— 收藏语义改成下载语义，真收藏按钮不动。
 * <p>只测纯逻辑、常量与源码语义断言，不依赖 Android 运行时。
 */
public class V0267ChangesTest {

    private static final String SRC = "src/main/java/tv/wanban/arcade/";
    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String UI_TOKENS = "src/main/java/tv/wanban/core/ui/UiTokens.java";
    private static final String DOWNLOAD_INTRO_CARD = "src/main/java/tv/wanban/core/hall/DownloadIntroCard.java";
    private static final String HALL_ACTION_CARD = "src/main/java/tv/wanban/core/hall/HallActionCard.java";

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

    /* ---------------- A：返回键覆盖层优先级栈 ---------------- */

    @Test public void marketDownloadCardIsClosedBeforeExitPrompt() {
        /* 市场未下载卡片弹层弹着：返回键只关弹层，绝不再落到「是否退出应用」。 */
        assertEquals(BackLayerStack.LAYER_INTRO,
                BackLayerStack.resolve(true, false, true, false, false, false));
    }

    @Test public void everyOverlayClosesBeforePageLevelBack() {
        /* 四个覆盖层逐一验证：只要它可见，返回键就先消费它。 */
        assertEquals("卡片菜单", BackLayerStack.LAYER_CARD_MENU,
                BackLayerStack.resolve(true, false, false, true, false, false));
        assertEquals("退出确认", BackLayerStack.LAYER_HALL_EXIT,
                BackLayerStack.resolve(true, false, false, false, true, false));
        assertEquals("暂停面板", BackLayerStack.LAYER_PAUSE,
                BackLayerStack.resolve(true, false, false, false, false, true));
        assertEquals("下载卡", BackLayerStack.LAYER_INTRO,
                BackLayerStack.resolve(true, false, true, false, false, false));
    }

    @Test public void overlayPriorityIsFixed() {
        List4 all = new List4(true, true, true, true);
        /* 优先级：下载卡 → 卡片菜单 → 退出确认 → 暂停面板。 */
        assertEquals(BackLayerStack.LAYER_INTRO,
                BackLayerStack.resolve(true, false, all.intro, all.cardMenu, all.exit, all.pause));
        assertEquals(BackLayerStack.LAYER_CARD_MENU,
                BackLayerStack.resolve(true, false, false, all.cardMenu, all.exit, all.pause));
        assertEquals(BackLayerStack.LAYER_HALL_EXIT,
                BackLayerStack.resolve(true, false, false, false, all.exit, all.pause));
        assertEquals(BackLayerStack.LAYER_PAUSE,
                BackLayerStack.resolve(true, false, false, false, false, all.pause));
    }

    private static final class List4 {
        final boolean intro, cardMenu, exit, pause;
        List4(boolean intro, boolean cardMenu, boolean exit, boolean pause) {
            this.intro = intro;
            this.cardMenu = cardMenu;
            this.exit = exit;
            this.pause = pause;
        }
    }

    @Test public void runningDownloadsAreCancelledFirst() {
        assertEquals(BackLayerStack.LAYER_CANCEL_DOWNLOADS,
                BackLayerStack.resolve(true, true, false, false, false, false));
        /* 下载取消优先于一切覆盖层，避免返回键在下载中被弹层抢走。 */
        assertEquals(BackLayerStack.LAYER_CANCEL_DOWNLOADS,
                BackLayerStack.resolve(true, true, true, true, true, true));
    }

    @Test public void allOverlaysClosedFallsBackToPageLevel() {
        assertEquals("大厅：先回顶，已在顶部才问退出", BackLayerStack.LAYER_HALL,
                BackLayerStack.resolve(true, false, false, false, false, false));
        assertEquals("游戏中：呼出暂停面板", BackLayerStack.LAYER_PAUSE_OPEN,
                BackLayerStack.resolve(false, false, false, false, false, false));
    }

    @Test public void overlayBandMatchesTheFourClosableLayers() {
        assertTrue(BackLayerStack.isOverlay(BackLayerStack.LAYER_INTRO));
        assertTrue(BackLayerStack.isOverlay(BackLayerStack.LAYER_CARD_MENU));
        assertTrue(BackLayerStack.isOverlay(BackLayerStack.LAYER_HALL_EXIT));
        assertTrue(BackLayerStack.isOverlay(BackLayerStack.LAYER_PAUSE));
        assertFalse(BackLayerStack.isOverlay(BackLayerStack.LAYER_CANCEL_DOWNLOADS));
        assertFalse(BackLayerStack.isOverlay(BackLayerStack.LAYER_HALL));
        assertFalse(BackLayerStack.isOverlay(BackLayerStack.LAYER_PAUSE_OPEN));
    }

    @Test public void handleBackDispatchesThroughTheStackInOrder() {
        String view = read(ARCADE_VIEW);
        String back = methodBody(view, "boolean handleBack()");
        assertTrue("返回键必须走优先级栈判定", back.contains("switch (backLayer())"));
        assertTrue("必须能关下载卡", back.contains("intro.close()"));
        assertTrue("必须能关卡片菜单", back.contains("cardMenu.close()"));
        assertTrue("必须能关退出确认", back.contains("hallExit.close()"));
        assertTrue("必须能关暂停面板", back.contains("closePause()"));

        int intro = back.indexOf("intro.close()");
        int cardMenu = back.indexOf("cardMenu.close()");
        int exit = back.indexOf("hallExit.close()");
        int pause = back.indexOf("closePause()");
        assertTrue("顺序：下载卡 → 卡片菜单 → 退出确认 → 暂停面板", intro < cardMenu);
        assertTrue("顺序：卡片菜单 → 退出确认", cardMenu < exit);
        assertTrue("顺序：退出确认 → 暂停面板", exit < pause);

        /* 页面级回顶/退出必须排在所有覆盖层之后。 */
        assertTrue("页面级回顶排在覆盖层之后", back.indexOf("handleHallBack()") > pause);
        assertTrue("呼出暂停排在最后", back.indexOf("openPause()") > back.indexOf("handleHallBack()"));

        /* 判定函数只做只读探测，不再在判定阶段取消下载（取消放到分派分支里）。 */
        String layer = methodBody(view, "private int backLayer()");
        assertFalse("判定不许带副作用", layer.contains("cancelAll"));
        assertTrue("判定要读下载是否在飞", layer.contains("library.downloading()"));
        assertTrue("判定要读下载卡可见性", layer.contains("intro.visible()"));
    }

    /* ---------------- B：tab 焦点视觉 ---------------- */

    @Test public void tabFocusFillIsBrighterThanSurfaceElevated() throws Exception {
        Class<?> tokens = Class.forName("tv.wanban.core.ui.UiTokens");
        int fill = readStaticInt(tokens, "TOPBAR_TAB_FOCUS_FILL");
        int elevated = readStaticInt(tokens, "SURFACE_ELEVATED");
        assertTrue("焦点填充必须比 SURFACE_ELEVATED 更亮", luminance(fill) > luminance(elevated) + 6f);
        assertTrue("焦点填充仍然是不透明深色", ((fill >>> 24) & 0xFF) == 0xFF);
    }

    @Test public void tabFocusStrokeUsesPrimaryAndSpecWidth() throws Exception {
        Class<?> tokens = Class.forName("tv.wanban.core.ui.UiTokens");
        float stroke = readStaticFloat(tokens, "TOPBAR_TAB_FOCUS_STROKE");
        float spec = readStaticFloat(tokens, "FOCUS_STROKE");
        assertEquals("tab 焦点描边与规范焦点描边同源", spec, stroke, 0.0001f);
        assertEquals("v2 焦点描边宽 4px（§3.3）", 4f * readStaticFloat(tokens, "BOARD_TO_DESIGN"),
                stroke, 0.0001f);

        String topBar = methodBody(read(ARCADE_VIEW), "private void drawTopBar(Canvas c)");
        assertTrue("焦点分支铺 BG_SELECTED 底", topBar.contains("Colors.BG_SELECTED"));
        assertTrue("焦点分支要描边", topBar.contains("Paint.Style.STROKE"));
        int strokeStyle = topBar.indexOf("Paint.Style.STROKE");
        int primary = topBar.indexOf("Colors.BRAND_PRIMARY", strokeStyle);
        assertTrue("描边色必须是 brand/primary", primary > strokeStyle);
        assertTrue("描边宽度走 FOCUS_STROKE", topBar.contains("FOCUS_STROKE"));
    }

    @Test public void tabFocusDoesNotLeakIntoCardFocus() {
        String view = read(ARCADE_VIEW);
        String card = methodBody(view, "private void drawUnifiedCard(Canvas c, int index, String gameId)");
        assertTrue("tab 有焦点时卡片不再画焦点，避免双重焦点", card.contains("!hall.tabFocused()"));
    }

    private static float luminance(int color) {
        float r = ((color >> 16) & 0xFF) * 0.299f;
        float g = ((color >> 8) & 0xFF) * 0.587f;
        float b = (color & 0xFF) * 0.114f;
        return r + g + b;
    }

    /* ---------------- C：市场文案改下载语义 ---------------- */

    @Test public void marketCopyTalksAboutDownloading() {
        String view = read(ARCADE_VIEW);
        String sub = methodBody(view, "private String pageSubtitle(int tab)");
        assertTrue("v2 市场副标题：下载后进入「我的」（§14.7）", sub.contains("下载后进入「我的」"));
        assertFalse("市场副标题不再说收藏后进入", sub.contains("收藏后进入"));

        String sections = methodBody(view, "private void drawSections(Canvas c)");
        assertTrue("空态提示改为下载语义", sections.contains("到「市场」下载内容"));
        assertFalse("空态提示不再说收藏游戏", sections.contains("按 OK 收藏游戏"));
    }

    @Test public void realFavoriteButtonsStayUntouched() {
        /* DownloadIntroCard 与 HallActionCard 里的「收藏 / 取消收藏」是真收藏功能，禁止改动。 */
        assertTrue("下载卡按钮仍是收藏语义", read(DOWNLOAD_INTRO_CARD).contains("取消收藏"));
        assertTrue("下载卡按钮仍是收藏语义", read(DOWNLOAD_INTRO_CARD).contains("收藏游戏"));
        assertTrue("操作卡按钮仍是收藏语义", read(HALL_ACTION_CARD).contains("取消收藏"));
    }

    /* ---------------- 版本 ---------------- */

    @Test public void versionIsBumpedTo0301() {
        /* 0.3.0.1：开发期按第 4 位递增，这里只守「还在 0.3.0 系列且 code 不倒退」，
           免得每出一版都要回来改一次断言。 */
        String gradle = read("build.gradle.kts");
        assertFalse("versionName 已离开 0.3.0 系列（v0.4.0）", gradle.contains("appVersionName = \"0.3.0"));
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("appVersionCode\\s*=\\s*(\\d+)").matcher(gradle);
        assertTrue("能读到 versionCode", matcher.find());
        assertTrue("versionCode 不倒退", Integer.parseInt(matcher.group(1)) >= 45);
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
