package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.core.settings.SettingsScreen;

/**
 * v0.4.0.4 单元覆盖：设置页双栏焦点导航 + 字号 / 盒子对齐口径。
 *
 * <p>导航规则：左栏上下切分类、最上按上交回顶部 tab；右 / OK 进右栏第一行；
 * 右栏上下切行且到边界停住，按左回左栏当前分类。版本与更新分类左栏 OK 也只先选右栏，
 * 再由右栏 OK 进子页。
 *
 * <p>排版规则对齐《玩伴TV UI 设计规范 v1.0》：字号只取 48 / 32 / 28 / 24 / 22 设计 px，
 * 20px 为绝对下限；文字在盒内按字体度量垂直居中，不再用顶边减 ascent 的易跳位写法。
 */
public class V0404SettingsNavTest {
    private static final String SETTINGS_SCREEN =
            "app/src/main/java/tv/wanban/core/settings/SettingsScreen.java";

    private static String read(String path) {
        for (String base : new String[] {"", "../"}) {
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

    /* ---------------- 一、首页双栏导航模型 ---------------- */

    @Test public void leftColumnMovesUpDownAndStaysInsideFullScreenNav() {
        assertEquals("v2 全屏无顶部 Tab：通用与操作按上停住不外抛",
                SettingsPage.CATEGORY_GENERAL, SettingsPage.movedCategory(SettingsPage.CATEGORY_GENERAL, -1));
        assertEquals("通用与操作按下：切到市场源管理",
                SettingsPage.CATEGORY_SOURCES,
                SettingsPage.movedCategory(SettingsPage.CATEGORY_GENERAL, 1));
        assertEquals("市场源管理按下：切到版本与更新",
                SettingsPage.CATEGORY_UPDATE,
                SettingsPage.movedCategory(SettingsPage.CATEGORY_SOURCES, 1));
        assertEquals("版本与更新按上：切回市场源管理",
                SettingsPage.CATEGORY_SOURCES,
                SettingsPage.movedCategory(SettingsPage.CATEGORY_UPDATE, -1));
        assertEquals("版本与更新按下：切到扩展与插件",
                SettingsPage.CATEGORY_PLUGINS,
                SettingsPage.movedCategory(SettingsPage.CATEGORY_UPDATE, 1));
        assertEquals("扩展与插件按上：切回版本与更新",
                SettingsPage.CATEGORY_UPDATE,
                SettingsPage.movedCategory(SettingsPage.CATEGORY_PLUGINS, -1));
        assertEquals("最下继续按下：停在原分类不循环",
                SettingsPage.CATEGORY_PLUGINS,
                SettingsPage.movedCategory(SettingsPage.CATEGORY_PLUGINS, 1));
    }

    @Test public void rightColumnMovesUpDownAndClampsAtEdges() {
        int rows = SettingsPage.HOME_ROW_COUNT;
        assertEquals("第一行按上：停在原地，不回跳左栏",
                0, SettingsPage.movedRow(0, -1, rows));
        assertEquals("最后一行按下：停在原地",
                rows - 1, SettingsPage.movedRow(rows - 1, 1, rows));
        assertEquals("中间正常下移", 2, SettingsPage.movedRow(1, 1, rows));
        assertEquals("中间正常上移", 1, SettingsPage.movedRow(2, -1, rows));
        assertEquals("版本与更新分类三行（当前版本 + 自动检查 + 下载代理）", 3,
                SettingsPage.homeRowCount(SettingsPage.CATEGORY_UPDATE));
        assertEquals("通用与操作分类六行（2026-12-29 删手机方向键行）", 6,
                SettingsPage.homeRowCount(SettingsPage.CATEGORY_GENERAL));
        assertEquals("市场源管理行数 = 刷新全部 + 源个数", 4,
                SettingsPage.homeRowCount(SettingsPage.CATEGORY_SOURCES, 3));
        assertEquals("扩展与插件分类三行（手柄 H5 / 布局 / 核心）", 3,
                SettingsPage.homeRowCount(SettingsPage.CATEGORY_PLUGINS));
        assertEquals("行高档：>4 行固定 96 / ≤4 行 112",
                96f, SettingsPage.rowHeight(5), 0.001f);
        assertEquals("行高档：4 行 112", 112f, SettingsPage.rowHeight(4), 0.001f);
        assertEquals("行高档：7 行起不再压缩，仍 96（超界交给按需滚动）", 96f, SettingsPage.rowHeight(7), 0.001f);
        assertEquals("行高档：12 行仍 96", 96f, SettingsPage.rowHeight(12), 0.001f);
        assertEquals("行距：>4 行固定 10 / ≤4 行 16",
                10f, SettingsPage.rowGap(5), 0.001f);
        assertEquals("行距：7 行起不再压缩，仍 10", 10f, SettingsPage.rowGap(7), 0.001f);
        assertEquals("版本与更新第一行按上停住",
                0, SettingsPage.movedRow(0, -1, SettingsPage.homeRowCount(SettingsPage.CATEGORY_UPDATE)));
        assertEquals("版本与更新第一行按下到自动更新行",
                SettingsPage.UPDATE_ROW_AUTO,
                SettingsPage.movedRow(0, 1, SettingsPage.homeRowCount(SettingsPage.CATEGORY_UPDATE)));
        assertEquals("最后一行按下停住",
                SettingsPage.UPDATE_ROW_PROXY,
                SettingsPage.movedRow(SettingsPage.UPDATE_ROW_PROXY, 1,
                        SettingsPage.homeRowCount(SettingsPage.CATEGORY_UPDATE)));
    }

    @Test public void focusIdsStillMapToCategoriesAndRows() {
        assertTrue(SettingsPage.isCategoryFocus(SettingsPage.CATEGORY_GENERAL));
        assertTrue(SettingsPage.isCategoryFocus(SettingsPage.CATEGORY_UPDATE));
        assertTrue(SettingsPage.isCategoryFocus(SettingsPage.CATEGORY_PLUGINS));
        assertFalse(SettingsPage.isCategoryFocus(SettingsPage.focusOfRow(0)));
        assertEquals(4, SettingsPage.focusOfRow(0));
        assertEquals(0, SettingsPage.rowOfFocus(SettingsPage.focusOfRow(0)));
    }

    @Test public void settingsScreenUsesTheNavigationModel() {
        String src = read(SETTINGS_SCREEN);
        assertTrue("左栏上下走 movedCategory", src.contains("SettingsPage.movedCategory(category, dy)"));
        assertTrue("右栏上下走 movedRow", src.contains("SettingsPage.movedRow(row, dy, rowCount())"));
        assertFalse("全屏设置不再把焦点交给顶部 tab", src.contains("view.settingsFocusTopTab()"));
        String activateHome = methodBody(src, "private void activateHome()");
        assertTrue("左栏 OK 选中右栏第一行",
                activateHome.contains("focus = SettingsPage.focusOfRow(0)"));
        assertEquals("activateHome 里只剩右栏进入更新子页这一处 enterUpdate", 1,
                count(activateHome, "enterUpdate()"));
        String moveHome = methodBody(src, "private boolean moveHome(int dy, int dx)");
        assertFalse("右栏到顶不再自动回跳左栏", moveHome.contains("if (row < 0)"));
        assertTrue("右栏按左回左栏", moveHome.contains("focus = category;"));
    }

    /* ---------------- 二、字号与排版口径 ---------------- */

    @Test public void typeScaleMatchesTheDesignSpec() throws Exception {
        assertEquals("H1 页面标题 48", 48f, staticFloat("TEXT_H1"), 0.001f);
        assertEquals("H2 分区标题 32", 32f, staticFloat("TEXT_H2"), 0.001f);
        assertEquals("正文上限 / 列表项标题 28", 28f, staticFloat("TEXT_ITEM"), 0.001f);
        assertEquals("正文基线 24", 24f, staticFloat("TEXT_BODY"), 0.001f);
        assertEquals("v2 辅助说明 ≥24 画板 px（Canvas 24 token 对齐）", 24f, staticFloat("TEXT_CAPTION"), 0.001f);
        assertTrue("所有字号都不低于 24 设计 px", staticFloat("TEXT_CAPTION") >= 24f);
    }

    @Test public void textIsCenteredInBoxesInsteadOfTopMinusAscent() {
        String src = read(SETTINGS_SCREEN);
        assertFalse("不再用 top - fm.ascent 的基线写法", src.contains("top - fm.ascent"));
        assertTrue("统一走盒内垂直居中", src.contains("baselineInBox("));
        assertTrue("焦点描边外扩绘制", src.contains("c.drawRoundRect(l - half, t - half, r + half, b + half"));
        assertFalse("废弃的 14 圆角档不再被引用", src.contains("SPEC_RADIUS_MD"));
    }

    /* ---------------- 工具 ---------------- */

    private static float staticFloat(String name) throws Exception {
        Field f = SettingsScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.getFloat(null);
    }

    private static int count(String source, String needle) {
        int n = 0, at = 0;
        while ((at = source.indexOf(needle, at)) >= 0) {
            n++;
            at += needle.length();
        }
        return n;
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
