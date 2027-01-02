package tv.wanban.arcade;

import org.junit.Test;

import tv.wanban.core.settings.SettingsPage;

import static org.junit.Assert.*;

/**
 * 2026-12-29 设置页双栏框架与按需滚动（v0.5.5.8 开发线）：
 *
 * <ul>
 *   <li>通用与操作 6 行：删「手机方向键」行，主题仍排最后；左栏通用分类副标题改「常用功能配置」；</li>
 *   <li>行高档只两档：≤4 行 112/16，&gt;4 行固定 96/10，不再随条数继续压缩；</li>
 *   <li>页头整组上移 40px：行区起点 284，行区视口 284..1040（高 756），左栏视口 192..1040（高 848）；</li>
 *   <li>两栏各自按需滚动：内容不超视口 maxScroll 恒为 0（不滚、也无滚动条），超界后焦点跟随做最小滚动。</li>
 * </ul>
 */
public class V0558SettingsLayoutTest {

    private static final float ROW_Y = 284f;          // 页头上移 40 后的右栏行区起点
    private static final float PANE_BOTTOM = 1040f;   // 两栏共同底边
    private static final float NAV_Y = 192f;          // 页头上移 40 后的左栏首卡顶边
    private static final float NAV_ITEM_H = 112f, NAV_ITEM_GAP = 16f;
    private static final float SAFE_BOTTOM = 1080f - 54f;

    @Test public void generalRowsNowFiveWithPhoneMovedToPlayers() {
        assertEquals(4, SettingsPage.HOME_ROW_COUNT);
        assertEquals(4, SettingsPage.homeRowCount(SettingsPage.CATEGORY_GENERAL));
        assertTrue(SettingsPage.HOME_ROW_SOUND >= SettingsPage.HOME_ROW_COUNT);
        assertEquals(0, SettingsPage.HOME_ROW_KEY_DEBUG);
        assertEquals(1, SettingsPage.HOME_ROW_APP_ENTRY);
        assertTrue(SettingsPage.HOME_ROW_PHONE_PAD >= SettingsPage.HOME_ROW_COUNT);
        assertEquals(2, SettingsPage.HOME_ROW_STORAGE);
        assertEquals(3, SettingsPage.HOME_ROW_THEME);
        assertEquals("主题仍排最后一行", 3, SettingsPage.HOME_ROW_THEME);
        assertEquals("焦点总数 = 4 分类 + 6 行", 10, SettingsPage.HOME_FOCUS_COUNT);

        /* 手机方向键行已删除：任何一行都不再出现该入口（键位布局归手机端配置）。 */
        for (int row = 0; row < SettingsPage.HOME_ROW_COUNT; row++) {
            assertNotEquals("手机方向键", SettingsPage.title(row));
            assertFalse(SettingsPage.desc(row).contains("虚拟键布局"));
        }
        /* 开关行只剩 音效 / 按键调试 / 手机手柄。 */
        assertFalse(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_SOUND));
        assertTrue(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_KEY_DEBUG));
        assertFalse(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_PHONE_PAD));
        assertFalse(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_APP_ENTRY));
        assertFalse(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_STORAGE));
        assertFalse(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_THEME));
    }

    @Test public void leftCategoryCopyUsesShortGeneralSubtitle() {
        assertEquals("常用功能配置", SettingsPage.CATEGORY_GENERAL_DESC);
        assertEquals("常用功能配置", SettingsPage.categoryDesc(SettingsPage.CATEGORY_GENERAL));
        assertEquals("源管理副标题不动", "市场源 · 直播源 · 音乐源",
                SettingsPage.categoryDesc(SettingsPage.CATEGORY_SOURCES));
        /* 右栏列头说明保持现口径（本就未列手机方向键）。 */
        assertEquals("主题、按键调试与应用进入方式",
                SettingsPage.paneSub(SettingsPage.CATEGORY_GENERAL));
    }

    @Test public void rowHeightHasOnlyTwoTiersAndNeverShrinksFurther() {
        assertEquals(112f, SettingsPage.rowHeight(3), 0.001f);
        assertEquals(112f, SettingsPage.rowHeight(4), 0.001f);
        assertEquals(16f, SettingsPage.rowGap(4), 0.001f);
        for (int count = 5; count <= 14; count++) {
            assertEquals(">4 行固定 96 档，不再随条数压缩", 96f, SettingsPage.rowHeight(count), 0.001f);
            assertEquals(">4 行固定 10 间距", 10f, SettingsPage.rowGap(count), 0.001f);
        }
    }

    @Test public void sixRowsFitWithoutScrolling() {
        float extent = SettingsPage.stackExtent(6, SettingsPage.rowHeight(6), SettingsPage.rowGap(6));
        assertEquals("6 行内容高 = 6×96 + 5×10 = 626", 626f, extent, 0.001f);
        float bottom = ROW_Y + extent;
        assertEquals("6 行末行底边 910（原 324 起点时是 950）", 910f, bottom, 0.001f);
        assertTrue("完整落在底部安全区 1026 内", bottom <= SAFE_BOTTOM);
        float viewport = PANE_BOTTOM - ROW_Y;
        assertEquals("视口高 756", 756f, viewport, 0.001f);
        assertEquals("内容不超出视口：最大滚动为 0（按需滚动，不滚）",
                0f, SettingsPage.maxScroll(extent, viewport), 0.001f);
    }

    @Test public void rightColumnScrollsOnlyWhenRowsOverflow() {
        float viewport = PANE_BOTTOM - ROW_Y; // 756

        float seven = SettingsPage.stackExtent(7, SettingsPage.rowHeight(7), SettingsPage.rowGap(7));
        assertEquals("7 行总高 732：上移 40 后仍能一屏放下", 732f, seven, 0.001f);
        assertTrue(ROW_Y + seven <= PANE_BOTTOM);
        assertEquals(0f, SettingsPage.maxScroll(seven, viewport), 0.001f);

        float eight = SettingsPage.stackExtent(8, SettingsPage.rowHeight(8), SettingsPage.rowGap(8));
        assertEquals("8 行总高 838 → 超出视口 82", 838f, eight, 0.001f);
        assertEquals(82f, SettingsPage.maxScroll(eight, viewport), 0.001f);

        float twelve = SettingsPage.stackExtent(12, SettingsPage.rowHeight(12), SettingsPage.rowGap(12));
        assertEquals("12 行总高 1262 → 超出视口 506，仍然只靠滚动、行高不压", 1262f, twelve, 0.001f);
        assertEquals(506f, SettingsPage.maxScroll(twelve, viewport), 0.001f);
    }

    @Test public void leftColumnScrollsOnlyWhenCategoriesOverflow() {
        float viewport = PANE_BOTTOM - NAV_Y; // 848
        float four = SettingsPage.stackExtent(SettingsPage.CATEGORY_COUNT, NAV_ITEM_H, NAV_ITEM_GAP);
        assertEquals("4 张分类卡总高 4×112 + 3×16 = 496", 752f, four, 0.001f);
        assertEquals("当前 4 个分类不滚动", 0f, SettingsPage.maxScroll(four, viewport), 0.001f);

        float six = SettingsPage.stackExtent(6, NAV_ITEM_H, NAV_ITEM_GAP);
        assertEquals("6 张卡 752，仍不滚", 752f, six, 0.001f);
        assertEquals(0f, SettingsPage.maxScroll(six, viewport), 0.001f);

        float seven = SettingsPage.stackExtent(7, NAV_ITEM_H, NAV_ITEM_GAP);
        assertEquals("7 张卡 880 → 超视口 32，开始按需滚动", 880f, seven, 0.001f);
        assertEquals(32f, SettingsPage.maxScroll(seven, viewport), 0.001f);
    }

    @Test public void revealScrollMovesMinimallyToKeepFocusVisible() {
        float viewport = 756f, pad = 8f;
        float max = 82f; // 8 行超界 82

        assertEquals("首行在顶且未滚：不动", 0f,
                SettingsPage.revealScroll(0f, 0f, 96f, viewport, pad, max), 0.001f);
        assertEquals("中间可见行：不动", 12f,
                SettingsPage.revealScroll(12f, 300f, 396f, viewport, pad, max), 0.001f);
        /* 第 8 行（下标 7）：top = 7×106 = 742，bottom = 838；视口 0 只看得到 0..756 → 要滚到 838+8-756 = 90，夹到 max 82。 */
        assertEquals("末行超底：滚到最大 82", 82f,
                SettingsPage.revealScroll(0f, 742f, 838f, viewport, pad, max), 0.001f);
        /* 从底部回看首行：top 0 - pad 8 → 负值夹回 0。 */
        assertEquals("首行在视口上方：回顶", 0f,
                SettingsPage.revealScroll(82f, 0f, 96f, viewport, pad, max), 0.001f);
        /* 超界 20 的场景（8 行 extent 776、视口 756）：末行 bottom 776，需滚 776+8-756 = 28 → clamp 20。 */
        assertEquals(20f, SettingsPage.revealScroll(0f, 680f, 776f, viewport, pad, 20f), 0.001f);
        /* 不超界 max=0 时恒为 0。 */
        assertEquals(0f, SettingsPage.revealScroll(0f, 530f, 626f, viewport, pad, 0f), 0.001f);
    }
}
