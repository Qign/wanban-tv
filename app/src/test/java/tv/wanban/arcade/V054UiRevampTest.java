package tv.wanban.arcade;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import tv.wanban.core.hall.DetailPage;
import tv.wanban.core.search.SearchModel;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.update.ReleaseInfo;
import tv.wanban.service.update.UpdateChannel;

import static org.junit.Assert.*;

/** UI 改版 v2（搜索、详情九宫格/FR-62、设置四页与弹窗、FR-63 完整更新说明、sources.json tabs）纯逻辑单测。 */
public class V054UiRevampTest {

    /* ---------------- 一、搜索页 SearchModel ---------------- */

    @Test public void searchRecentDeduplicatesOrdersAndCapsAtFour() {
        SearchModel m = SearchModel.fromStored("");
        assertEquals(4, m.recent().size()); // 首次默认 4 个示例
        m.addRecent("贪吃蛇");
        assertEquals("贪吃蛇", m.recent().get(0));
        assertEquals("重复关键词去重后仍只有 4 条", 4, m.recent().size());
        m.addRecent("魂斗罗");
        m.addRecent("超级玛丽");
        m.addRecent("坦克");
        m.addRecent("冒险岛");
        assertEquals("超出上限只保留最近 4 条", SearchModel.RECENT_MAX, m.recent().size());
        assertEquals("冒险岛", m.recent().get(0));
        assertEquals("坦克", m.recent().get(1));
        SearchModel restored = SearchModel.fromStored(m.persist());
        assertEquals(m.recent(), restored.recent());
    }

    @Test public void searchAppendOnlyAcceptsLettersAndSpace() {
        SearchModel m = new SearchModel();
        m.clear();
        m.append('s');
        m.append('1');
        m.append('-');
        m.append(' ');
        m.append('N');
        assertEquals("只收 A–Z（小写转大写）与空格", "S N", m.query());
        assertTrue(m.hasQuery());
        m.deleteLast();
        m.deleteLast();
        assertEquals("S", m.query());
    }

    @Test public void searchMatchesNameOrIdWithCaseInsensitiveTokens() {
        assertTrue(SearchModel.matches("坦克大战", "fc_tank", "tank"));
        assertTrue(SearchModel.matches("坦克大战", "fc_tank", "坦克 大战"));
        assertTrue(SearchModel.matches("Super Mario", "fc_mario", "super mario"));
        assertFalse(SearchModel.matches("坦克大战", "fc_tank", "坦克 飞机"));
        assertFalse("空查询不匹配全部", SearchModel.matches("坦克大战", "fc_tank", "  "));
    }

    @Test public void searchKeyboardLayoutAndMovement() {
        assertEquals("A", SearchModel.keyLabel(SearchModel.KEY_A));
        assertEquals("删除", SearchModel.keyLabel(SearchModel.KEY_DELETE));
        assertEquals("清空", SearchModel.keyLabel(SearchModel.KEY_CLEAR));
        assertEquals("搜索", SearchModel.keyLabel(SearchModel.KEY_SEARCH));
        assertEquals(29, SearchModel.KEY_COUNT);
        /* 0.5.2.5 反馈 6：7 列 × 4 行字母（A–G / H–N / O–U / V–Z），第 5 行独立功能键。 */
        assertEquals(7, SearchModel.KEY_COLS);
        assertEquals(0, SearchModel.keyCol(SearchModel.KEY_DELETE));
        assertEquals(4, SearchModel.keyRow(SearchModel.KEY_DELETE));
        assertEquals(2, SearchModel.keyCol(SearchModel.KEY_SEARCH));
        assertEquals("A 按上出界停住", SearchModel.KEY_A, SearchModel.moveKey(SearchModel.KEY_A, 0, -1));
        assertEquals("A 按右到 B", 1, SearchModel.moveKey(SearchModel.KEY_A, 1, 0));
        assertEquals("第 1 行第 2 列（J）按下到第 2 行第 2 列（Q）", 16, SearchModel.moveKey(9, 0, 1));
        assertEquals("第 2 行末列（U=20）右移停住不跨界", 20, SearchModel.moveKey(20, 1, 0));
        assertEquals("第 2 行第 5 列（T=19）按下到第 3 行末键 Z", 25, SearchModel.moveKey(19, 0, 1));
        assertEquals("第 3 行第 3 列（X=24）按下到功能行映射到清空键", SearchModel.KEY_CLEAR, SearchModel.moveKey(24, 0, 1));
    }

    /* ---------------- 二、自定义源 tabs 解析 ---------------- */

    @Test public void marketSourceParsesDeclaredTabs() throws Exception {
        String json = "{\"schemaVersion\":1,\"sources\":[{"
                + "\"id\":\"custom\",\"name\":\"自定义源\",\"schema\":\"fc-rom-v1\","
                + "\"manifest\":\"https://example.com/index.json\","
                + "\"tabs\":[{\"label\":\"全部\"},{\"label\":\"动作\",\"split\":\"genre\",\"games\":[\"g1\",\"g2\"]},"
                + "{\"label\":\"\"},{\"label\":\"动作\"}]}]}";
        List<String> warnings = new ArrayList<String>();
        MarketSources ms = MarketSources.parse(json, warnings);
        assertEquals(1, ms.all().size());
        MarketSources.Source s = ms.all().get(0);
        assertTrue(s.hasTabs());
        assertEquals("空 label 跳过、重复 label 去重后剩 2 个页签", 2, s.tabs.length);
        assertEquals("全部", s.tabs[0].label);
        assertEquals("动作", s.tabs[1].label);
        assertEquals("genre", s.tabs[1].split);
        assertArrayEquals(new String[]{"g1", "g2"}, s.tabs[1].games);
    }

    @Test public void marketSourceWithoutValidTabsFallsBackToNoTabRow() throws Exception {
        String json = "{\"schemaVersion\":1,\"sources\":["
                + "{\"id\":\"a\",\"name\":\"A\",\"schema\":\"wanban-v2\",\"manifest\":\"https://a.com/i.json\",\"tabs\":[]},"
                + "{\"id\":\"b\",\"name\":\"B\",\"schema\":\"wanban-v2\",\"manifest\":\"https://b.com/i.json\"}]}";
        MarketSources ms = MarketSources.parse(json, new ArrayList<String>());
        assertFalse(ms.all().get(0).hasTabs());
        assertFalse(ms.all().get(1).hasTabs());
        assertEquals(0, ms.all().get(0).tabs == null ? 0 : ms.all().get(0).tabs.length);
    }

    /* ---------------- 三、详情页九宫格与 FR-62 ---------------- */

    @Test public void detailNineGridPositionsAndOneStepToCenter() {
        assertEquals(196f, DetailPage.CELL_W, 0.001f);
        assertEquals(160f, DetailPage.CELL_H, 0.001f);
        assertEquals(CELL_CENTER(DetailPage.CELL_FAVORITE), 244f, 0.001f);
        assertEquals(32f, DetailPage.CELL_X[DetailPage.CELL_CLOSE], 0.001f);
        assertEquals(456f, DetailPage.CELL_X[DetailPage.CELL_REMOVE], 0.001f);
        assertEquals(448f, DetailPage.CELL_Y[DetailPage.CELL_OPEN], 0.001f);

        /* 四邻格朝中心按一下到正中主键 */
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_FAVORITE, 0, 1, true, true));
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_CLOSE, 1, 0, true, true));
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_REMOVE, 0, 1, true, true));
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_OPEN, 0, -1, true, true));

        /* 中心四向移动，隐藏邻格时停住 */
        assertEquals(DetailPage.CELL_FAVORITE, DetailPage.moveCell(DetailPage.CELL_PRIMARY, 0, -1, true, true));
        assertEquals(DetailPage.CELL_CLOSE, DetailPage.moveCell(DetailPage.CELL_PRIMARY, -1, 0, true, true));
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_PRIMARY, 1, 0, false, true));
        assertEquals(DetailPage.CELL_OPEN, DetailPage.moveCell(DetailPage.CELL_PRIMARY, 0, 1, true, true));
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_PRIMARY, 0, 1, true, false));
    }

    private static float CELL_CENTER(int cell) { return DetailPage.CELL_X[cell]; }

    @Test public void detailTouchHitAndVisibilityFollowMode() {
        /* 面板画板原点 (1108,232)：正中主键左上角 (1352,504) */
        int hit = DetailPage.cellAt(1108f, 232f, 1352f + 10f, 504f + 10f, true, true);
        assertEquals(DetailPage.CELL_PRIMARY, hit);
        assertEquals(-1, DetailPage.cellAt(1108f, 232f, 1108f + 10f, 232f + 10f, false, true));
        assertTrue(DetailPage.cellVisible(DetailPage.CELL_PRIMARY, false, false));
        assertFalse(DetailPage.cellVisible(DetailPage.CELL_REMOVE, false, true));
        assertFalse(DetailPage.cellVisible(DetailPage.CELL_OPEN, true, false));
    }

    @Test public void detailPrimaryLabelsForThreeModes() {
        assertEquals("打开", DetailPage.primaryLabel(DetailPage.MODE_INSTALLED, "1.0", 0, false));
        assertEquals("下载", DetailPage.primaryLabel(DetailPage.MODE_DOWNLOAD, "1.2", 0, false));
        assertEquals("下载更新 1.2", DetailPage.primaryLabel(DetailPage.MODE_UPDATE, "1.2", 0, false));
        assertEquals("后台下载", DetailPage.primaryLabel(DetailPage.MODE_UPDATE, "1.2", 45, true));
        assertEquals("已收藏", DetailPage.favoriteLabel(true));
        assertEquals("收藏", DetailPage.favoriteLabel(false));
        assertEquals("确认移除", DetailPage.removeLabel(true));
        assertEquals("移除", DetailPage.removeLabel(false));
    }

    @Test public void removeButtonReachableFromAllNeighborPaths() {
        /* 0.5.2.7 回归：遥控器不能卡死在收藏/关闭格到不了右上「移除」 */
        assertEquals(DetailPage.CELL_REMOVE, DetailPage.moveCell(DetailPage.CELL_FAVORITE, 1, 0, true, false));
        assertEquals(DetailPage.CELL_FAVORITE, DetailPage.moveCell(DetailPage.CELL_CLOSE, 0, -1, true, false));
        assertEquals(DetailPage.CELL_REMOVE, DetailPage.moveCell(DetailPage.CELL_PRIMARY, 1, 0, true, false));
        assertEquals(DetailPage.CELL_CLOSE, DetailPage.moveCell(DetailPage.CELL_OPEN, -1, 0, true, true));
        assertEquals(DetailPage.CELL_PRIMARY, DetailPage.moveCell(DetailPage.CELL_FAVORITE, 1, 0, false, false));
    }

    @Test public void detailDownloadingShowsBackgroundAndCancelAtRightMiddle() {
        assertTrue(DetailPage.cellVisible(DetailPage.CELL_CANCEL_DOWNLOAD, false, false, true));
        assertFalse(DetailPage.cellVisible(DetailPage.CELL_CANCEL_DOWNLOAD, true, true, false));
        assertEquals(DetailPage.CELL_CANCEL_DOWNLOAD,
                DetailPage.moveCell(DetailPage.CELL_PRIMARY, 1, 0, false, false, true));
        assertEquals(DetailPage.CELL_PRIMARY,
                DetailPage.moveCell(DetailPage.CELL_CANCEL_DOWNLOAD, -1, 0, false, false, true));
        assertEquals(DetailPage.CELL_CANCEL_DOWNLOAD,
                DetailPage.cellAt(1108f, 232f, 1108f + 456f + 20f, 232f + 272f + 20f, false, false, true));
        assertEquals(-1,
                DetailPage.cellAt(1108f, 232f, 1108f + 456f + 20f, 232f + 272f + 20f, false, false, false));
    }

    @Test public void fr62EntryModesAndInstalledRouting() {
        assertEquals(DetailPage.ENTRY_SMART, DetailPage.parseEntryMode(null));
        assertEquals(DetailPage.ENTRY_SMART, DetailPage.parseEntryMode("unknown"));
        assertEquals(DetailPage.ENTRY_DIRECT, DetailPage.parseEntryMode(DetailPage.entryModeKey(DetailPage.ENTRY_DIRECT)));
        assertEquals(DetailPage.ENTRY_DETAIL, DetailPage.parseEntryMode(DetailPage.entryModeKey(DetailPage.ENTRY_DETAIL)));
        assertEquals(DetailPage.ENTRY_SMART, DetailPage.parseEntryMode(DetailPage.entryModeKey(DetailPage.ENTRY_SMART)));

        /* direct：任何已下载项都直接打开 */
        assertFalse(DetailPage.opensDetailForInstalled(DetailPage.ENTRY_DIRECT, true));
        assertFalse(DetailPage.opensDetailForInstalled(DetailPage.ENTRY_DIRECT, false));
        /* detail：任何已下载项都先进详情 */
        assertTrue(DetailPage.opensDetailForInstalled(DetailPage.ENTRY_DETAIL, false));
        /* smart（默认）：仅最近刷新标记可更新时进详情 */
        assertTrue(DetailPage.opensDetailForInstalled(DetailPage.ENTRY_SMART, true));
        assertFalse(DetailPage.opensDetailForInstalled(DetailPage.ENTRY_SMART, false));
    }

    /* ---------------- 四、设置四页与弹窗模型 ---------------- */

    @Test public void settingsFourPagesRowCountsHeightsAndEntryValue() {
        assertEquals(4, SettingsPage.CATEGORY_COUNT);
        assertEquals(5, SettingsPage.homeRowCount(SettingsPage.CATEGORY_GENERAL));
        assertEquals(1, SettingsPage.homeRowCount(SettingsPage.CATEGORY_SOURCES, 0));
        assertEquals(4, SettingsPage.homeRowCount(SettingsPage.CATEGORY_SOURCES, 3));
        assertEquals(3, SettingsPage.homeRowCount(SettingsPage.CATEGORY_UPDATE));
        assertEquals(3, SettingsPage.homeRowCount(SettingsPage.CATEGORY_PLUGINS));
        assertEquals(96f, SettingsPage.rowHeight(5), 0.001f);
        assertEquals(112f, SettingsPage.rowHeight(4), 0.001f);
        assertEquals(10f, SettingsPage.rowGap(5), 0.001f);
        assertEquals(16f, SettingsPage.rowGap(4), 0.001f);
        assertFalse(SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_APP_ENTRY));
        assertEquals("先进入详情页",
                SettingsPage.homeValue(SettingsPage.HOME_ROW_APP_ENTRY, true, false, false, false, "", DetailPage.ENTRY_DETAIL));
        assertEquals("智能详情页",
                SettingsPage.homeValue(SettingsPage.HOME_ROW_APP_ENTRY, true, false, false, false, "", DetailPage.ENTRY_SMART));
        assertEquals("应用详情入口", SettingsPage.APP_ENTRY_TITLE);
        assertEquals("3 分钟前", SettingsPage.relativeTime(1_000_000L, 1_000_000L + 180_000L));
        assertEquals("刚刚", SettingsPage.relativeTime(1_000_000L, 1_000_000L + 10_000L));
    }

    /* ---------------- 五、FR-63 完整更新说明解析与预览截断 ---------------- */

    @Test public void releaseBodyKeepsFullLinesWhilePreviewTruncates() {
        String longItem = "这是一条非常长的更新说明用于验证正文不被四十六字截断同时卡片预览只展示前四十六个字并追加省略号符号";
        String body = "## 新增功能\n- " + longItem + "\n- 第二条改动\n- 第三条改动\n- 第四条改动";
        String bodyJson = body.replace("\n", "\\n");
        String json = "{\"tag_name\":\"v0.6.0\",\"prerelease\":false,"
                + "\"published_at\":\"2026-12-25T10:00:00Z\",\"body\":\"" + bodyJson + "\","
                + "\"assets\":[{\"name\":\"wanban.apk\",\"size\":1024,"
                + "\"browser_download_url\":\"https://example.com/wanban.apk\"}]}";
        ReleaseInfo r = ReleaseInfo.parse(json, UpdateChannel.STABLE);
        assertNotNull(r);
        assertEquals("0.6.0", r.version);
        assertEquals("完整正文保留原始 body", body, r.body);
        assertEquals("正文 4 条要点（标题不计入）", 4, r.noteItemCount());
        assertEquals(longItem, r.noteLines.get(1).text);
        assertEquals("预览最多 3 条", 3, r.previewNotes().size());
        assertTrue("预览单条超 46 字截断加省略号",
                r.previewNotes().get(0).endsWith("…") && r.previewNotes().get(0).length() == 47);
        assertEquals("正式版", r.channelLabel());

        /* 无 body 时用 notes 兜底构造 */
        ReleaseInfo fallback = ReleaseInfo.of("0.5.9", "2026-12-20",
                java.util.Arrays.asList("修复 A"), null, "https://example.com/a.apk", 10L, UpdateChannel.STABLE);
        assertFalse(fallback.body.isEmpty());
        assertEquals(1, fallback.noteItemCount());
    }
}
