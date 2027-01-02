package tv.wanban.arcade;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import tv.wanban.core.settings.SettingsPage;
import tv.wanban.core.ui.Theme;
import tv.wanban.core.ui.UiTokens;

import static org.junit.Assert.*;

/**
 * v0.5.5.7：设置 › 通用与操作新增「主题」行，四套大厅主色预设（极光蓝 / 松绿 / 樱粉 / 中性冷银）。
 *
 * <p>约束：
 * <ul>
 *   <li>主题只改 4 个语义色（主色 / 成功态 / 选中底 / 焦点底），结构性暗色底、文字色阶、琥珀提示色不变；</li>
 *   <li>旧别名 PRIMARY / SUCCESS / FOCUS_SURFACE / TOPBAR_TAB_FOCUS_FILL 随 applyTheme 同步；</li>
 *   <li>手机手柄固定常量（PAD_*）不随主题变，小应用 AppPalette / 手柄浮层保持原配色；</li>
 *   <li>持久化 id 未知 / 空时回落默认蓝色，保证升级与脏数据安全。</li>
 * </ul>
 */
public class V0557ThemeTest {

    @Before public void reset() {
        Theme.DEFAULT.apply();
    }

    @After public void cleanup() {
        Theme.DEFAULT.apply();
    }

    @Test public void fourPresetsWithAgreedColors() {
        assertEquals("四套预设", 4, Theme.ALL.length);
        assertSame(Theme.BLUE, Theme.ALL[0]);
        assertEquals("极光蓝", Theme.BLUE.label);
        assertEquals(0xFF6E7CFF, Theme.BLUE.primary);
        assertEquals(0xFF4ADE9B, Theme.BLUE.success);
        assertEquals(0xFF2A3345, Theme.BLUE.bgSelected);
        assertEquals(0xFF222A3A, Theme.BLUE.bgFocus);

        assertEquals("松绿", Theme.GREEN.label);
        assertEquals(0xFF5AC97C, Theme.GREEN.primary);
        assertEquals("松绿成功态走青绿，避开主色绿", 0xFF3FD4C0, Theme.GREEN.success);
        assertEquals(0xFF22372D, Theme.GREEN.bgSelected);
        assertEquals(0xFF1C2C25, Theme.GREEN.bgFocus);

        assertEquals("樱粉", Theme.PINK.label);
        assertEquals(0xFFEE7BB0, Theme.PINK.primary);
        assertEquals(0xFF45D0A8, Theme.PINK.success);
        assertEquals(0xFF3A2432, Theme.PINK.bgSelected);
        assertEquals(0xFF2A1C24, Theme.PINK.bgFocus);

        assertEquals("中性冷银", Theme.NEUTRAL.label);
        assertEquals(0xFFD5DCE8, Theme.NEUTRAL.primary);
        assertEquals(0xFF6AD6A6, Theme.NEUTRAL.success);
        assertEquals(0xFF2C3341, Theme.NEUTRAL.bgSelected);
        assertEquals(0xFF232A36, Theme.NEUTRAL.bgFocus);
    }

    @Test public void applyWritesTokensAndLegacyAliases() {
        Theme.GREEN.apply();
        assertEquals(0xFF5AC97C, UiTokens.Colors.BRAND_PRIMARY);
        assertEquals(0xFF3FD4C0, UiTokens.Colors.STATUS_SUCCESS);
        assertEquals(0xFF22372D, UiTokens.Colors.BG_SELECTED);
        assertEquals(0xFF1C2C25, UiTokens.Colors.BG_FOCUS);
        assertEquals("旧别名 PRIMARY 跟随主色", 0xFF5AC97C, UiTokens.PRIMARY);
        assertEquals("旧别名 SUCCESS 跟随成功态", 0xFF3FD4C0, UiTokens.SUCCESS);
        assertEquals("旧别名 FOCUS_SURFACE 跟随焦点底", 0xFF1C2C25, UiTokens.FOCUS_SURFACE);
        assertEquals("顶栏 tab 焦点底跟随选中底", 0xFF22372D, UiTokens.TOPBAR_TAB_FOCUS_FILL);

        Theme.NEUTRAL.apply();
        assertEquals(0xFFD5DCE8, UiTokens.Colors.BRAND_PRIMARY);
        assertEquals(0xFF6AD6A6, UiTokens.Colors.STATUS_SUCCESS);

        Theme.BLUE.apply();
        assertEquals("切回默认恢复原蓝色", 0xFF6E7CFF, UiTokens.Colors.BRAND_PRIMARY);
        assertEquals(0xFF4ADE9B, UiTokens.Colors.STATUS_SUCCESS);
    }

    @Test public void structuralColorsAndAccentStayNeutralAcrossThemes() {
        for (Theme t : Theme.ALL) {
            t.apply();
            assertEquals("琥珀提示色不随主题变", 0xFFFFC46B, UiTokens.Colors.BRAND_ACCENT);
            assertEquals("ERROR 不随主题变", 0xFFFF7A7A, UiTokens.Colors.STATUS_ERROR);
            assertEquals("常态底不随主题变（用户拍板保持中性）", 0xFF161A23, UiTokens.Colors.BG_SURFACE);
            assertEquals("页面底不随主题变", 0xFF0A0C11, UiTokens.Colors.BG_BASE);
            assertEquals("主文字色不随主题变", 0xFFF4F6FA, UiTokens.Colors.TEXT_PRIMARY);
            assertEquals("次文字色不随主题变", 0xFFC3CBDB, UiTokens.Colors.TEXT_SECONDARY);
        }
    }

    @Test public void handheldPadConstantsAreFrozen() {
        assertEquals("手柄固定主色 = 原蓝", 0xFF6E7CFF, UiTokens.PAD_PRIMARY);
        assertEquals("手柄固定成功绿 = 原绿", 0xFF4ADE9B, UiTokens.PAD_SUCCESS);
        assertEquals("手柄固定焦点底 = 原焦点底", 0xFF222A3A, UiTokens.PAD_FOCUS_SURFACE);
        assertEquals("虚拟按键按下现状仍是主色 @60%", 0x996E7CFF, UiTokens.PAD_FILL_ON);
        for (Theme t : Theme.ALL) {
            t.apply();
            assertEquals("手柄主色不随主题变", 0xFF6E7CFF, UiTokens.PAD_PRIMARY);
            assertEquals("手柄成功色不随主题变", 0xFF4ADE9B, UiTokens.PAD_SUCCESS);
            assertEquals("手柄焦点底不随主题变", 0xFF222A3A, UiTokens.PAD_FOCUS_SURFACE);
        }
    }

    @Test public void idLookupFallsBackToDefault() {
        assertSame(Theme.BLUE, Theme.byId(null));
        assertSame(Theme.BLUE, Theme.byId(""));
        assertSame(Theme.BLUE, Theme.byId("no-such-theme"));
        assertSame(Theme.GREEN, Theme.byId("green"));
        assertSame(Theme.PINK, Theme.byId("pink"));
        assertSame(Theme.NEUTRAL, Theme.byId("neutral"));
        assertEquals(0, Theme.indexOf(null));
        assertEquals(0, Theme.indexOf("bogus"));
        assertEquals(1, Theme.indexOf("green"));
        assertEquals(2, Theme.indexOf("pink"));
        assertEquals(3, Theme.indexOf("neutral"));
        assertSame(Theme.BLUE, Theme.byIndex(-1));
        assertSame(Theme.BLUE, Theme.byIndex(99));
        assertSame(Theme.NEUTRAL, Theme.byIndex(3));
    }

    @Test public void settingsThemeRowCopyAndLayout() {
        assertEquals("主题", SettingsPage.title(SettingsPage.HOME_ROW_THEME));
        assertEquals("大厅主色与选中 / 状态配色", SettingsPage.THEME_ROW_DESC);
        assertEquals("首页 6 行（2026-12-29 删手机方向键行）", 4, SettingsPage.HOME_ROW_COUNT);
        assertEquals("主题是最后一行", SettingsPage.HOME_ROW_COUNT - 1, SettingsPage.HOME_ROW_THEME);
        assertFalse("主题是弹窗行，不是开关", SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_THEME));
        assertEquals("6 行用 96 标准档（不再压行高）", 96f, SettingsPage.rowHeight(6), 0.001f);
        assertEquals("6 行间距 10", 10f, SettingsPage.rowGap(6), 0.001f);
        assertEquals("页头上移 40 后行区起点 284，6 行末行底边 910 = 284 + 6×96 + 5×10", 910f,
                284f + 6 * SettingsPage.rowHeight(6) + 5 * SettingsPage.rowGap(6), 0.001f);
        assertTrue("末行完整落在底部安全区 1026 内，无需滚动",
                284f + 6 * SettingsPage.rowHeight(6) + 5 * SettingsPage.rowGap(6) <= 1080f - 54f);
        assertEquals("主题行数值 = 当前主题名",
                "樱粉", SettingsPage.homeValue(SettingsPage.HOME_ROW_THEME,
                        true, false, false, false, "", 0, "樱粉"));
        assertEquals("未传主题名时回落默认主题名",
                "极光蓝", SettingsPage.homeValue(SettingsPage.HOME_ROW_THEME,
                        true, false, false, false, "", 0));
    }
}
