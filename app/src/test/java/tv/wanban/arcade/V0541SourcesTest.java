package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.market.SourceRules;

import static org.junit.Assert.*;

/** v0.5.4.1：源管理页（市场源 / 直播源）与手机竖屏通用入口、网格卡默认封面。 */
public class V0541SourcesTest {

    /* ---------------- 一、源规则（D-061 开放生态校验） ---------------- */

    @Test public void validateRejectsMissingOrInsecureInput() {
        List<String> urls = new ArrayList<String>();
        List<String> names = new ArrayList<String>();
        assertFalse(SourceRules.validate("market", "", "https://a.com/index.json", urls, names).ok);
        assertFalse(SourceRules.validate("market", "A", "http://a.com/index.json", urls, names).ok);
        assertFalse("直播源必须是 m3u 节目单",
                SourceRules.validate("live", "L", "https://a.com/index.json", urls, names).ok);
        assertFalse("源地址不能带空格",
                SourceRules.validate("market", "A", "https://a.com/a b.json", urls, names).ok);
        assertFalse("名称过长", SourceRules.validate("market", "1234567890123456789012345",
                "https://a.com/index.json", urls, names).ok);
    }

    @Test public void validateAcceptsMarketAndLiveAndDetectsConflicts() {
        List<String> urls = new ArrayList<String>(Arrays.asList("https://a.com/index.json"));
        List<String> names = new ArrayList<String>(Arrays.asList("已有源"));
        SourceRules.Result okMarket = SourceRules.validate("market", "新源",
                "https://b.com/index.json", urls, names);
        assertTrue(okMarket.ok);
        assertEquals(SourceRules.OK_MARKET, okMarket.message);
        assertTrue("直播源 m3u 通过", SourceRules.validate("live", "我的直播",
                "https://b.com/tv.m3u", new ArrayList<String>(), new ArrayList<String>()).ok);
        SourceRules.Result dupUrl = SourceRules.validate("market", "另一个",
                "https://a.com/index.json", urls, names);
        assertFalse(dupUrl.ok);
        assertTrue(dupUrl.message.contains("id 冲突"));
        assertFalse("同名源拒绝",
                SourceRules.validate("market", "已有源", "https://c.com/index.json", urls, names).ok);
    }

    @Test public void idIsStablePerTypeAndUrl() {
        assertEquals(SourceRules.idFor("market", "https://a.com/index.json"),
                SourceRules.idFor("market", "  https://a.com/index.json  "));
        assertTrue(SourceRules.idFor("market", "https://a.com/x.json").startsWith("cm-"));
        assertTrue(SourceRules.idFor("live", "https://a.com/x.m3u").startsWith("cl-"));
    }

    /* ---------------- 二、源管理页文案 / 状态 / 焦点布局 ---------------- */

    @Test public void sourcePageCopyMatchesDesign() {
        assertEquals("源管理", SettingsPage.CATEGORY_SOURCES_TITLE);
        assertEquals("市场源 · 直播源 · 音乐源", SettingsPage.CATEGORY_SOURCES_DESC);
        assertEquals("市场源", SettingsPage.SRC_TAB_MARKET);
        assertEquals("直播源", SettingsPage.SRC_TAB_LIVE);
        assertEquals("音乐源", SettingsPage.SRC_TAB_MUSIC);
        assertEquals("＋ 添加源", SettingsPage.SRC_ADD_LABEL);
        assertEquals("刷新全部", SettingsPage.SRC_REFRESH_ALL);
        assertEquals("已启用 · 默认 · 不可关闭", SettingsPage.sourceStatus(true, false, true, true));
        assertEquals("已启用 · 默认", SettingsPage.sourceStatus(true, true, true, true));
        assertEquals("已启用 · 可关闭", SettingsPage.sourceStatus(true, true, true, false));
        assertEquals("已停用", SettingsPage.sourceStatus(false, true, false, false));
        assertEquals("内置集成 · wanban-apps · 随 App 下发",
                SettingsPage.sourceMeta("market", true, false, "wanban-apps", false));
        assertEquals("内置 · fc-rom · 可关闭",
                SettingsPage.sourceMeta("market", true, false, "fc-rom", false));
        assertEquals("用户添加 · 可关闭 · 可删除",
                SettingsPage.sourceMeta("market", false, true, "cm-1", false));
        assertEquals("直播源 · 央视 / 地方 · 随 App 下发",
                SettingsPage.sourceMeta("live", true, false, "builtin-live", true));
        assertEquals("直播源 · 自定义 m3u · 设为默认后生效",
                SettingsPage.sourceMeta("live", false, true, "cl-1", true));
        assertEquals("默认 · 生效中", SettingsPage.liveSourceStatus(true, true, true));
        assertEquals("默认 · 生效中 · 不可关闭", SettingsPage.liveSourceStatus(false, true, true));
        assertEquals("备选 · 未生效", SettingsPage.liveSourceStatus(true, true, false));
        assertEquals("已停用", SettingsPage.liveSourceStatus(true, false, false));
    }

    @Test public void sourceFocusRowsCountTabsAddRefreshRowsAndDeletes() {
        assertEquals("v0.5.5.1 解锁音乐源页签，tab 占 0..2", 2, SettingsPage.SRC_ROW_TAB_MUSIC);
        assertEquals(5, SettingsPage.SRC_ROW_SOURCE_BASE);
        assertEquals("3 tab + 添加 + 刷新 + 2 内置源", 7,
                SettingsPage.sourceRowCount(2, 0));
        assertEquals("两个自定义源各带删除按钮", 11, SettingsPage.sourceRowCount(4, 2));
    }

    /* ---------------- 三、添加源屏幕键盘 ---------------- */

    @Test public void keyboardLayoutsHaveFixedKeyCountsAndActions() {
        assertEquals(43, SettingsPage.keyCount(false));
        assertEquals(50, SettingsPage.keyCount(true));
        assertEquals("A", SettingsPage.keyLabel(false, 0));
        assertEquals("完成", SettingsPage.keyLabel(false, SettingsPage.keyCount(false) - 1));
        assertEquals("完成", SettingsPage.keyLabel(true, SettingsPage.keyCount(true) - 1));
        List<String> urlKeys = new ArrayList<String>();
        for (int i = 0; i < SettingsPage.keyCount(true); i++) urlKeys.add(SettingsPage.keyLabel(true, i));
        assertTrue(urlKeys.contains(":"));
        assertTrue(urlKeys.contains("/"));
        assertTrue(urlKeys.contains("."));
        assertTrue(urlKeys.contains("-"));
        assertTrue(urlKeys.contains("_"));
        assertTrue(urlKeys.contains("?"));
    }

    @Test public void keyboardApplyKeyEditsText() {
        assertEquals("AB", SettingsPage.applyKey("A", "B", 24));
        assertEquals("A ", SettingsPage.applyKey("A", "空格", 24));
        assertEquals("A", SettingsPage.applyKey("AB", "⌫", 24));
        assertEquals("AB", SettingsPage.applyKey("AB", "完成", 24));
        assertEquals("", SettingsPage.applyKey("ABC", "清空", 24));
        assertEquals("AB", SettingsPage.applyKey("AB", "C", 2));
    }

    @Test public void keyboardMoveRespectsRowBounds() {
        assertEquals("左边界停住", 0, SettingsPage.moveKey(false, 0, -1, 0));
        assertEquals("A 右移 B", 1, SettingsPage.moveKey(false, 0, 1, 0));
        assertEquals("字母区首行 10 列，A 下移到 K", 10, SettingsPage.moveKey(false, 0, 0, 1));
        assertEquals("最后一行只有 3 键，上移停在最后一行", 42,
                SettingsPage.moveKey(false, 42, 0, 1));
        assertEquals("URL 首行 a → j 到 9", 9, SettingsPage.moveKey(true, 0, 9, 0));
    }

    /* ---------------- 四、宿主源码接线与手机 H5 页面 ---------------- */

    @Test public void settingsScreenDrawsSourcesPageAndPopups() throws Exception {
        String src = read("app/src/main/java/tv/wanban/core/settings/SettingsScreen.java");
        assertTrue("源管理页入口", src.contains("drawSourcesPage(c)"));
        assertTrue("类型 tab 绘制", src.contains("drawSrcTabs(c)"));
        assertTrue("摘要卡与添加源按钮", src.contains("SRC_ADD_LABEL"));
        assertTrue("已配置源列表", src.contains("SRC_LIST_MARKET"));
        assertTrue("添加源弹窗", src.contains("drawSrcAddPopup(c)"));
        assertTrue("添加源扫码弹窗", src.contains("drawSrcQrPopup(c)"));
        assertTrue("通用手机入口弹窗", src.contains("drawPhoneHubPopup(c)"));
        assertTrue("屏幕键盘", src.contains("drawSrcKeyboard(c"));
        assertTrue("手机 H5 回传事件", src.contains("public void onHubEvent(String json)"));
    }

    @Test public void phonePadServerServesHubPageAndRoutesHubMessages() throws Exception {
        String pad = read("app/src/main/java/tv/wanban/service/pad/PhonePadServer.java");
        assertTrue("hub 页面资产", pad.contains("www/hub.html"));
        assertTrue("hub 路由", pad.contains("\"/hub\".equals(path)"));
        assertTrue("hubUrl 由同一会话地址派生", pad.contains("replace(\"/handheld?\", \"/hub?\")"));
        assertTrue("hub 报文交给 SourceHub", pad.contains("SourceHub.handle(context, text)"));
        String hub = read("app/src/main/assets/www/hub.html");
        assertTrue("竖屏视口", hub.contains("width=device-width"));
        assertTrue("市场源 / 直播源 tab", hub.contains("市场源") && hub.contains("直播源"));
        assertTrue("返回旧手柄页（不改旧页）", hub.contains("/handheld?t="));
        assertTrue("校验回传", hub.contains("hub_result") && hub.contains("hub_state"));
        assertTrue("手柄页未被改动", read("app/src/main/assets/www/handheld.html").contains("手机手柄"));
    }

    @Test public void sourceStoreAndHubStayWired() throws Exception {
        String store = read("app/src/main/java/tv/wanban/service/market/SourceStore.java");
        assertTrue("自定义源落盘", store.contains("wanban_sources"));
        assertTrue("内置默认源不可关闭", store.contains("内置默认源不可关闭"));
        assertTrue("内置源不可删除", store.contains("内置源不可删除"));
        assertTrue("市场源变更后同步 AppLibrary", store.contains("syncDefaultSource()"));
        String hub = read("app/src/main/java/tv/wanban/service/market/SourceHub.java");
        assertTrue(hub.contains("\"state\"") && hub.contains("\"add\"") && hub.contains("\"toggle\"")
                && hub.contains("\"remove\"") && hub.contains("\"default\"") && hub.contains("\"validate\""));
        String market = read("app/src/main/java/tv/wanban/service/market/MarketSources.java");
        assertTrue("合并自定义市场源", market.contains("SourceStore.get(context)") && market.contains("invalidate()"));
        String live = read("app/src/main/java/tv/wanban/arcade/LiveProbeActivity.java");
        assertTrue("自定义直播源默认优先", live.contains("customLiveDefaultUrl()"));
        assertTrue("内置直播源开关生效", live.contains("liveBuiltinEnabled()"));
    }

    @Test public void unifiedCardDefaultsToCoverAndDropsTextIconPlate() throws Exception {
        String view = read("app/src/main/java/tv/wanban/core/hall/ArcadeView.java");
        String card = methodBody(view, "private void drawUnifiedCardAt(");
        assertTrue("默认铺封面", card.contains("drawBitmapInRoundRect(c, coverArt, x, y, w, h, r, true)"));
        assertFalse("文字 icon 不再使用 fallbackIcon 方块底", card.contains("UiTokens.fallbackIcon("));
        assertTrue("透明 icon 支持", card.contains("isTransparentIcon(ownIcon)"));
        assertTrue("无图首字直接落底部色块", card.contains("FALLBACK_LETTER_SIZE"));
    }

    private static String read(String path) throws Exception {
        String stripped = path.startsWith("app/") ? path.substring(4) : path;
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + stripped);
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }

    private static String methodBody(String source, String signature) {
        int from = source.indexOf(signature);
        if (from < 0) throw new IllegalStateException("找不到方法：" + signature);
        int depth = 0;
        for (int i = source.indexOf('{', from); i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return source.substring(from, i + 1);
        }
        throw new IllegalStateException("方法未闭合：" + signature);
    }
}
