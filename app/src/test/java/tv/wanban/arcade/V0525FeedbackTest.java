package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.BeforeClass;
import org.junit.Test;
import tv.wanban.core.search.SearchModel;
import tv.wanban.core.ui.UiTokens;

/**
 * 0.5.2.5（2026-12-25 日记「0.5.2.4反馈」8 条）回归测试。
 * 纯逻辑（拼音首字母、穿透映射、配色对比度）直接执行，View 层接线用源码结构断言守护。
 */
public class V0525FeedbackTest {

    private static final String ARCADE_VIEW = "src/main/java/tv/wanban/core/hall/ArcadeView.java";
    private static final String SETTINGS_SCREEN = "src/main/java/tv/wanban/core/settings/SettingsScreen.java";

    @BeforeClass public static void installWebApps() { TestWebApps.install(); }

    /* ---------------- 反馈 2：设置左栏按右键进右侧 ---------------- */

    @Test public void settingsLeftColumnRightKeyEntersRightList() {
        String src = read(SETTINGS_SCREEN);
        String body = methodBody(src, "private boolean moveHome(int dy, int dx)");
        int rightBranch = body.indexOf("if (dx > 0)");
        int guard = body.indexOf("if (dx < 0 || dy == 0)");
        assertTrue("右键分支必须排在 dy == 0 提前返回之前", rightBranch >= 0 && guard > rightBranch);
        assertTrue(body.contains("SettingsPage.focusOfRow(0)"));
        assertTrue("保留确认键进右栏的既有口径", body.contains("dx < 0 || dy == 0"));
    }

    /* ---------------- 反馈 3：市场页先落源切换按钮，去掉配置按钮 ---------------- */

    @Test public void marketHeadKeepsOnlySourceButtonAndSupportsKeyboardPicker() {
        String view = read(ARCADE_VIEW);
        String drawBtn = methodBody(view, "private void drawMarketHeadButtons(Canvas c)");
        assertTrue(drawBtn.contains("市场源："));
        assertFalse("源配置按钮已取消", drawBtn.contains("配置"));
        assertFalse("旧配置按钮几何常量不再保留", view.contains("HEAD_BTN_CFG_W"));
        assertTrue("源切换按钮右缘对齐内容右缘 1792", view.contains("HEAD_BTN_SRC_RIGHT = 1792f"));
        assertTrue("卡片焦点排除源切换按钮焦点态", methodBody(view, "private void drawUnifiedCard(")
                .contains("sourceButtonFocused"));

        String onKey = methodBody(view, "public boolean onKeyDown(int keyCode, KeyEvent event)");
        int picker = onKey.indexOf("handleMarketPickerKey(keyCode,event)");
        int search = onKey.indexOf("if(searchOpen)");
        assertTrue("源选择弹层优先吃方向/确认/返回键，不穿透到背后卡片", picker >= 0 && search > picker);

        String start = methodBody(view, "private void startSelected()");
        assertTrue("顶栏确认切到 focusedTab 页", start.contains("selectHallTab(hall.focusedTab())"));
        assertTrue("源切换按钮确认打开选源弹层", start.contains("if(hall.sourceButtonFocused()){openMarketPicker();return;}"));
    }

    /* ---------------- 反馈 4 / 5：市场确认与菜单键统一小应用详情卡 ---------------- */

    @Test public void marketDownloadAndMenuKeyBothUseDetailPage() {
        String view = read(ARCADE_VIEW);
        String start = methodBody(view, "private void startSelected()");
        assertFalse("市场未下载卡片不再弹旧介绍卡 intro.open", start.contains("intro.open"));
        assertTrue("未安装/未就绪统一打开小应用详情卡", start.contains("openDetailPage(id)"));

        String menu = methodBody(view, "private void openCardMenu()");
        assertTrue("菜单键统一呼出新详情卡", menu.contains("openDetailPage(id)"));
        assertFalse("不再弹旧卡片菜单 cardMenu.open", menu.contains("cardMenu.open"));
        assertTrue("我的与市场页都允许菜单键呼出（只拦截设置 Tab）",
                menu.contains("hall.tab() == HallModel.TAB_SETTINGS"));
        assertFalse("未下载市场卡也允许菜单键呼出详情卡", menu.contains("HallCardText.READY"));
    }

    /* ---------------- 反馈 6：搜索页首字母与左右穿透映射 ---------------- */

    @Test public void pinyinInitialsMatchChineseNames() {
        assertEquals("tkdz", SearchModel.pinyinInitials("坦克大战"));
        assertEquals("tcs", SearchModel.pinyinInitials("贪吃蛇"));
        assertEquals("hdl", SearchModel.pinyinInitials("魂斗罗"));
        assertEquals("cjml", SearchModel.pinyinInitials("超级玛丽"));
        assertEquals("elsfk", SearchModel.pinyinInitials("俄罗斯方块"));
        assertEquals("ylbfq", SearchModel.pinyinInitials("音乐播放器"));

        assertTrue(SearchModel.matches("坦克大战", "fc_tank", "tkdz"));
        assertTrue(SearchModel.matches("坦克大战", "fc_tank", "tk"));
        assertTrue(SearchModel.matches("坦克大战", "fc_tank", "TKDZ"));
        assertTrue("空格分词各片段分别可命中首字母", SearchModel.matches("坦克大战", "fc_tank", "tk dz"));
        assertFalse(SearchModel.matches("贪吃蛇", "fc_snake", "tkdz"));
        assertTrue("原有子串匹配不受影响", SearchModel.matches("坦克大战", "fc_tank", "坦克"));
    }

    @Test public void searchKeyboardAndRecentPenetrationMapping() {
        assertEquals(7, SearchModel.KEY_COLS);
        assertEquals(26, SearchModel.KEY_DELETE);
        assertEquals(27, SearchModel.KEY_CLEAR);
        assertEquals(28, SearchModel.KEY_SEARCH);
        assertEquals(4, SearchModel.keyRow(SearchModel.KEY_SEARCH));
        assertEquals(0, SearchModel.keyCol(SearchModel.KEY_DELETE));

        assertEquals(6, SearchModel.rowLastKey(0));
        assertEquals(13, SearchModel.rowLastKey(1));
        assertEquals(20, SearchModel.rowLastKey(2));
        assertEquals(25, SearchModel.rowLastKey(3));
        assertEquals(SearchModel.KEY_DELETE, SearchModel.rowFirstKey(4));

        assertEquals("首行末键 G 右穿透到最近第 1 项", 0, SearchModel.chipForKey(6, 4));
        assertEquals("第 2 行末键 U 右穿透到最近第 3 项", 2, SearchModel.chipForKey(20, 4));
        assertEquals("最近项不足时夹取到最后一项", 1, SearchModel.chipForKey(20, 2));
        assertEquals("功能行右穿透到最近第 1 项", 0, SearchModel.chipForKey(SearchModel.KEY_SEARCH, 4));
        assertEquals("无最近搜索时不跨区", -1, SearchModel.chipForKey(6, 0));

        assertEquals(6, SearchModel.keyForChip(0, 4));
        assertEquals(13, SearchModel.keyForChip(1, 4));
        assertEquals(20, SearchModel.keyForChip(2, 4));
        assertEquals(25, SearchModel.keyForChip(3, 4));

        String view = read(ARCADE_VIEW);
        String move = methodBody(view, "private void searchMove(int dx, int dy)");
        assertTrue("输入态支持右穿透到最近搜索", move.contains("chipForKey"));
        assertTrue("最近搜索支持左穿透回键盘", move.contains("keyForChip"));
        assertTrue("最近搜索绘制在右侧 SEARCH_RECENT_X 列", methodBody(view, "private float searchChipLeft()")
                .contains("SEARCH_RECENT_X"));
    }

    /* ---------------- 反馈 8：回退图标配色偏暗、低饱和、白字可读 ---------------- */

    @Test public void fallbackPaletteIsMutedAndReadable() {
        int[] plates = UiTokens.Colors.FALLBACK_PLATE;
        int[] icons = UiTokens.Colors.FALLBACK_ICON;
        assertEquals(8, plates.length);
        assertEquals(8, icons.length);
        for (int i = 0; i < 8; i++) {
            double plateContrast = contrastWithWhite(plates[i]);
            double iconContrast = contrastWithWhite(icons[i]);
            assertTrue("底盘 " + i + " 保持深底（对比度 > 7）", plateContrast > 7.0);
            assertTrue("图标 " + i + " 白字对比度 ≥ 4.5，实际 " + iconContrast, iconContrast >= 4.5);
            float iconSat = saturation(icons[i]);
            assertTrue("图标 " + i + " 饱和度柔和（≤ 0.52），实际 " + iconSat, iconSat <= 0.52f);
        }
        int sampled = UiTokens.fallbackPlate("坦克大战");
        boolean inPalette = false;
        for (int pColor : plates) if (pColor == sampled) inPalette = true;
        assertTrue("fallbackPlate 始终从 FALLBACK_PLATE 取色", inPalette);
    }

    /* ---------------- 工具 ---------------- */

    private static float saturation(int color) {
        float r = ((color >> 16) & 0xFF) / 255f, g = ((color >> 8) & 0xFF) / 255f, b = (color & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max == 0f ? 0f : (max - min) / max;
    }

    private static double contrastWithWhite(int color) {
        return 1.05 / (relativeLuminance(color) + 0.05);
    }

    private static double relativeLuminance(int color) {
        double[] c = new double[3];
        int[] shift = {16, 8, 0};
        for (int i = 0; i < 3; i++) {
            double v = ((color >> shift[i]) & 0xFF) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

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
}
