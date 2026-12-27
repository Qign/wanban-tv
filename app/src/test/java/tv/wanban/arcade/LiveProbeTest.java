package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import tv.wanban.service.live.LiveProbeConfig;

/** 直播源（m3u 节目单）解析与「宿主不内置播放流地址」边界守门。 */
public final class LiveProbeTest {

    private static final String MANIFEST = "{"
            + "\"version\":2,"
            + "\"source\":\"https://raw.githubusercontent.com/vbskycn/iptv/refs/heads/master/tv/iptv4.m3u\""
            + "}";

    private static final String M3U = ""
            + "#EXTM3U x-tvg-url=\"http://epg.example.invalid/e.xml\"\n"
            + "#EXTINF:-1 tvg-name=\"CCTV13\" tvg-logo=\"https://example.invalid/logo.png\" group-title=\"央视频道\", CCTV13\n"
            + "http://example.invalid/live/cctv13.m3u8\n"
            + "#EXTINF:-1 tvg-name=\"CGTN法语\" group-title=\"央视频道\", CGTN, 法语\n"
            + "https://example.invalid/cgtn.m3u8?token=1&t=2\n"
            + "#EXTINF:-1 tvg-name=\"支持作者\" tvg-logo=\"\" group-title=\"央视频道\", 支持作者\n"
            + "https://example.invalid/ad.mp4\n"
            + "#EXTINF:-1 tvg-name=\"2013年春晚\" group-title=\"春晚频道\", 2013年春晚\n"
            + "https://example.invalid/2013.mp4\n"
            + "#EXTINF:-1 tvg-name=\"2026-12-26 18:06:45\" tvg-id=\"更新时间\" group-title=\"更新时间\", 2026-12-26 18:06:45\n"
            + "https://example.invalid/meta.mp4\n"
            + "#EXTINF:-1 tvg-name=\"坏链接\" group-title=\"其他\", 坏链接\n"
            + "https://example.invalid/live.flv\n"
            + "#EXTINF:-1 group-title=\"卫视频道\", 东方卫视\n"
            + "http://example.invalid/dfws.m3u8\n"
            + "#EXTINF:-1 group-title=\"卫视频道\", 东方卫视\n"
            + "http://example.invalid/dfws.m3u8\n";

    @Test public void manifestPointsToDistributionRepoOnly() {
        assertTrue(LiveProbeConfig.MANIFEST_URL.contains("Qign/wanban-apps/main/live-probe.json"));
        assertTrue(LiveProbeConfig.PROXY_URL.contains("Qign/wanban-apps/main/live-probe.json"));
        assertFalse(LiveProbeConfig.MANIFEST_URL.toLowerCase(java.util.Locale.US).contains(".m3u8"));
        assertFalse(LiveProbeConfig.PROXY_URL.toLowerCase(java.util.Locale.US).contains(".m3u8"));
        assertTrue("兜底源是节目单地址（.m3u）而非播放流",
                LiveProbeConfig.DEFAULT_SOURCE.startsWith("https://raw.githubusercontent.com/")
                        && LiveProbeConfig.DEFAULT_SOURCE.endsWith("/tv/iptv4.m3u"));
    }

    @Test public void parseSourceReadsV2Manifest() throws Exception {
        List<String> warnings = new ArrayList<String>();
        String source = LiveProbeConfig.parseSource(MANIFEST, warnings);
        assertEquals("https://raw.githubusercontent.com/vbskycn/iptv/refs/heads/master/tv/iptv4.m3u", source);
        assertTrue(warnings.isEmpty());
    }

    @Test public void parseSourceRejectsWrongVersionOrBadUrl() throws Exception {
        try {
            LiveProbeConfig.parseSource("{\"version\":1,\"items\":[]}", new ArrayList<String>());
            org.junit.Assert.fail("expected ParseException");
        } catch (tv.wanban.service.market.MiniJson.ParseException expected) {
            assertTrue(expected.getMessage().contains("version"));
        }
        List<String> warnings = new ArrayList<String>();
        assertNull("非 m3u 地址的 source 不接受",
                LiveProbeConfig.parseSource("{\"version\":2,\"source\":\"https://example.invalid/a.flv\"}", warnings));
        assertEquals(1, warnings.size());
        assertNull(LiveProbeConfig.parseSource("{\"version\":2,\"source\":\"\"}", new ArrayList<String>()));
    }

    @Test public void proxyMirrorOnlyForRawGithub() {
        String raw = "https://raw.githubusercontent.com/vbskycn/iptv/refs/heads/master/tv/iptv4.m3u";
        assertEquals("https://gh-proxy.com/raw.githubusercontent.com/vbskycn/iptv/refs/heads/master/tv/iptv4.m3u",
                LiveProbeConfig.proxyMirror(raw));
        assertNull(LiveProbeConfig.proxyMirror("https://example.invalid/a.m3u"));
        assertNull(LiveProbeConfig.proxyMirror(null));
    }

    @Test public void parseM3uGroupsFiltersAndDedupes() {
        List<String> warnings = new ArrayList<String>();
        List<LiveProbeConfig.Channel> channels = LiveProbeConfig.parseM3u(M3U, warnings);
        assertEquals(4, channels.size());
        assertEquals("CCTV13", channels.get(0).name);
        assertEquals("央视频道", channels.get(0).group);
        assertEquals("http://example.invalid/live/cctv13.m3u8", channels.get(0).url);
        assertEquals("CGTN, 法语", channels.get(1).name);
        assertEquals("https://example.invalid/cgtn.m3u8?token=1&t=2", channels.get(1).url);
        assertEquals("2013年春晚", channels.get(2).name);
        assertEquals("春晚频道", channels.get(2).group);
        assertEquals("东方卫视", channels.get(3).name);
        assertEquals("卫视频道", channels.get(3).group);
        // 跳过：支持作者（广告）、更新时间（元信息）、坏链接（flv）、东方卫视重复项
        assertEquals(4, warnings.size());
    }

    @Test public void parseM3uHandlesEmptyAndMalformedInput() {
        assertTrue(LiveProbeConfig.parseM3u(null, new ArrayList<String>()).isEmpty());
        assertTrue(LiveProbeConfig.parseM3u("", new ArrayList<String>()).isEmpty());
        assertTrue(LiveProbeConfig.parseM3u("#EXTM3U\n", new ArrayList<String>()).isEmpty());
        List<LiveProbeConfig.Channel> bare = LiveProbeConfig.parseM3u(
                "http://example.invalid/no-extinf.m3u8\n", new ArrayList<String>());
        assertTrue("没有 EXTINF 的裸地址不进入节目单", bare.isEmpty());
    }

    @Test public void urlGuards() {
        assertTrue(LiveProbeConfig.isM3uUrl("https://example.invalid/tv/iptv4.m3u"));
        assertTrue(LiveProbeConfig.isM3uUrl("https://example.invalid/tv/iptv4.m3u?raw=1"));
        assertTrue(LiveProbeConfig.isM3uUrl("https://example.invalid/tv/iptv4.m3u8"));
        assertFalse(LiveProbeConfig.isM3uUrl("https://example.invalid/tv/iptv4.txt"));
        assertFalse(LiveProbeConfig.isM3uUrl("ftp://example.invalid/tv/iptv4.m3u"));
        assertTrue(LiveProbeConfig.isStreamUrl("http://example.invalid/a/b.m3u8"));
        assertTrue(LiveProbeConfig.isStreamUrl("https://example.invalid/a.m3u8?k=v&t=1"));
        assertTrue(LiveProbeConfig.isStreamUrl("HTTPS://EXAMPLE.INVALID/A.MP4"));
        assertFalse(LiveProbeConfig.isStreamUrl("ftp://example.invalid/a.m3u8"));
        assertFalse(LiveProbeConfig.isStreamUrl("https://example.invalid/a.flv"));
        assertFalse(LiveProbeConfig.isStreamUrl("https://example.invalid/a.m3u8.txt"));
        assertFalse(LiveProbeConfig.isStreamUrl(null));
        assertTrue(LiveProbeConfig.isWebViewUrl("webview://https://yangshipin.cn/tv/home?pid=600001859"));
        assertFalse(LiveProbeConfig.isWebViewUrl("https://yangshipin.cn/tv/home"));
        assertFalse(LiveProbeConfig.isWebViewUrl("webview://ftp://example.invalid/a"));
        assertFalse(LiveProbeConfig.isWebViewUrl(null));
        assertEquals("https://yangshipin.cn/tv/home?pid=600001859",
                LiveProbeConfig.stripWebViewPrefix("webview://https://yangshipin.cn/tv/home?pid=600001859"));
        assertEquals("http://example.invalid/a.m3u8",
                LiveProbeConfig.stripWebViewPrefix("http://example.invalid/a.m3u8"));
    }

    @Test public void parseGenrePlaylistSkipsWebviewAndKeepsM3u8AndMp4() {
        /* v0.5.4.2：直播源只处理 .m3u8 / .mp4 直链，webview:// 网页地址解析时直接跳过。 */
        String genre = ""
                + "央视频道,#genre#\n"
                + "CCTV1,webview://https://yangshipin.cn/tv/home?pid=600001859\n"
                + "CCTV1,webview://https://yangshipin.cn/tv/home?pid=600001859\n"
                + "坏链接,webview://ftp://example.invalid/a\n"
                + "卫视频道,#genre#\n"
                + "浙江卫视4K,http://ali-xwl.cztv.com/live/channel4k2160p.m3u8\n"
                + "CCTV,法语,webview://https://www.cgtn.com/channel\n"
                + "春晚,https://example.invalid/2026/chunwan.mp4\n";
        List<String> warnings = new ArrayList<String>();
        List<LiveProbeConfig.Channel> channels = LiveProbeConfig.parseM3u(genre, warnings);
        assertEquals(2, channels.size());
        assertEquals("浙江卫视4K", channels.get(0).name);
        assertFalse(channels.get(0).web);
        assertEquals("http://ali-xwl.cztv.com/live/channel4k2160p.m3u8", channels.get(0).url);
        assertEquals("卫视频道", channels.get(0).group);
        assertEquals("春晚", channels.get(1).name);
        assertEquals("https://example.invalid/2026/chunwan.mp4", channels.get(1).url);
        assertFalse("mp4 点播分组保留", channels.get(1).web);
        assertEquals(4, warnings.size());
        assertTrue(LiveProbeConfig.looksLikePlaylist(genre));
        assertFalse(LiveProbeConfig.looksLikePlaylist("http://example.invalid/a.m3u8\n"));
    }

    @Test public void extinfPlaylistAlsoSkipsWebviewChannels() {
        String extinf = "#EXTM3U\n"
                + "#EXTINF:-1 group-title=\"网页\",CCTV1 网页\n"
                + "webview://https://yangshipin.cn/tv/home?pid=600001859\n"
                + "#EXTINF:-1 group-title=\"直播\",浙江卫视\n"
                + "https://example.invalid/zj.m3u8\n";
        List<String> warnings = new ArrayList<String>();
        List<LiveProbeConfig.Channel> channels = LiveProbeConfig.parseM3u(extinf, warnings);
        assertEquals(1, channels.size());
        assertEquals("浙江卫视", channels.get(0).name);
        assertFalse(channels.get(0).web);
        assertEquals(1, warnings.size());
    }

    @Test public void manifestDeclaresProbeClassCorrectly() throws Exception {
        File manifest = new File("src/main/AndroidManifest.xml");
        if (!manifest.isFile()) manifest = new File("../app/src/main/AndroidManifest.xml");
        assertTrue("AndroidManifest.xml not found", manifest.isFile());
        String text = new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8);
        assertTrue("探针类在 tv.wanban.arcade 包根下，Manifest 应声明 .LiveProbeActivity",
                text.contains("android:name=\".LiveProbeActivity\""));
        assertFalse("namespace 已是 tv.wanban.arcade，禁止重复 .arcade 前缀",
                text.contains("android:name=\".arcade.LiveProbeActivity\""));
        assertTrue("直播页由宿主内部拉起，不再对外导出（也不需要 adb 调试）",
                text.contains("android:exported=\"false\""));
    }

    @Test public void livePageHasChannelListOverlay() throws Exception {
        File view = new File("src/main/java/tv/wanban/arcade/LiveProbeActivity.java");
        if (!view.isFile()) view = new File("../app/src/main/java/tv/wanban/arcade/LiveProbeActivity.java");
        String source = new String(Files.readAllBytes(view.toPath()), StandardCharsets.UTF_8);
        assertTrue("OK 键打开节目单", source.contains("openList()"));
        assertTrue("双栏确认走 LiveListNav", source.contains("nav.confirm()"));
        assertTrue("↑↓ 走双栏模型（左栏切组 / 右栏选台）",
                source.contains("nav.up()") && source.contains("nav.down()"));
        assertTrue("← / → 走双栏模型（→ 进右栏、← 回左栏）",
                source.contains("nav.left()") && source.contains("nav.right()"));
        assertFalse("旧的单层 moveRow/moveGroup 交互已移除",
                source.contains("moveRow(") || source.contains("moveGroup("));
        assertTrue("m3u 解析来源 LiveProbeConfig.parseM3u", source.contains("LiveProbeConfig.parseM3u("));
        assertTrue("远程清单 v2 取源", source.contains("LiveProbeConfig.parseSource("));
        assertTrue("节目单识别走 LiveProbeConfig（兼容 #genre#）",
                source.contains("LiveProbeConfig.looksLikePlaylist("));
        assertTrue("网页频道按需创建系统 WebView", source.contains("new WebView(this)")
                && source.contains("playWeb("));
        assertTrue("仅放行 http(s) 站内跳转", source.contains("blockNonHttpNavigation("));
        assertFalse("不执行直播源里的 ujs 脚本", source.contains("evaluateJavascript("));
    }

    /* ---------- 节目单双栏焦点：左栏分组 / 右栏频道 ---------- */

    private static LiveListNav sampleNav() {
        LiveListNav nav = new LiveListNav();
        List<String> names = java.util.Arrays.asList("央视频道", "卫视频道", "其他");
        List<int[]> members = java.util.Arrays.asList(
                new int[]{0, 1}, new int[]{2, 3}, new int[]{4});
        nav.setGroups(names, members, 3); /* 正在播放：卫视频道第 2 个（总表下标 3） */
        return nav;
    }

    @Test public void navOpensOnLeftPaneSyncedToPlayingChannel() {
        LiveListNav nav = sampleNav();
        nav.open(3);
        assertEquals("打开时焦点在左栏", LiveListNav.PANE_LEFT, nav.pane());
        assertEquals("左栏光标落在正在播放频道所在分组", 1, nav.group());
        assertEquals("右栏光标落在正在播放的频道行", 1, nav.row());
        assertEquals("右栏预览的是当前分组频道", 3, nav.currentChannelIndex());
    }

    @Test public void navLeftPaneUpDownMovesGroupsOnly() {
        LiveListNav nav = sampleNav();
        nav.open(3);
        nav.down();
        assertEquals("左栏 ↓ 只切分组，不进入右栏", LiveListNav.PANE_LEFT, nav.pane());
        assertEquals("左栏 ↓ 切到下一分组", 2, nav.group());
        assertEquals("切到不含播放中的分组时右栏光标回首个频道", 0, nav.row());
        nav.down();
        assertEquals("左栏到底不越界", 2, nav.group());
        nav.up();
        assertEquals("回到正在播放频道所在分组", 1, nav.group());
        assertEquals("右栏光标对准该组的播放中频道", 1, nav.row());
        nav.up();
        assertEquals(0, nav.group());
        assertEquals("首组无播放频道时右栏光标在首项", 0, nav.row());
        assertEquals("左栏 ↑ 始终停留在左栏", LiveListNav.PANE_LEFT, nav.pane());
    }

    @Test public void navOkOrRightEntersRightPaneWithoutSwitching() {
        LiveListNav nav = sampleNav();
        nav.open(3);
        assertEquals("左栏按 OK 只切焦点，不换台", -1, nav.confirm());
        assertEquals("OK 后焦点到右栏", LiveListNav.PANE_RIGHT, nav.pane());
        assertEquals("未确认前分组不变", 1, nav.group());

        nav.open(3);
        nav.right();
        assertEquals("→ 进入右栏", LiveListNav.PANE_RIGHT, nav.pane());
        nav.open(3);
        nav.left();
        assertEquals("左栏按 ← 原地不动", LiveListNav.PANE_LEFT, nav.pane());
    }

    @Test public void navRightPaneUpDownSelectsAndOkConfirms() {
        LiveListNav nav = sampleNav();
        nav.open(3);
        nav.right();
        nav.up();
        assertEquals("右栏 ↑ 选上一频道", 0, nav.row());
        nav.up();
        assertEquals("右栏顶不越界", 0, nav.row());
        nav.down();
        nav.down();
        assertEquals("右栏 ↓ 选到末尾不回绕", 1, nav.row());
        assertEquals("右栏 OK 返回选中频道总表下标", 3, nav.confirm());
        assertEquals("确认后焦点仍在右栏", LiveListNav.PANE_RIGHT, nav.pane());
        nav.right();
        assertEquals("右栏再按 → 不越界到别处", LiveListNav.PANE_RIGHT, nav.pane());
    }

    @Test public void navLeftKeyFromRightPaneReturnsToLeftPane() {
        LiveListNav nav = sampleNav();
        nav.open(3);
        nav.right();
        nav.up();
        assertEquals(0, nav.row());
        nav.left();
        assertEquals("右栏按 ← 回到左栏", LiveListNav.PANE_LEFT, nav.pane());
        assertEquals("回到左栏后分组不变", 1, nav.group());
        assertEquals("回到左栏后右栏预览光标保留", 0, nav.row());
        nav.down();
        assertEquals("左栏 ↓ 切组后右栏跟随新组", 2, nav.group());
        assertEquals("切组后右栏立即显示新组频道", 4, nav.currentChannelIndex());
    }

    @Test public void navRefreshKeepsCursorAndCanResyncToPlaying() {
        LiveListNav nav = sampleNav();
        nav.open(3);
        nav.down();
        nav.setGroups(java.util.Arrays.asList("央视频道", "卫视频道", "其他"),
                java.util.Arrays.asList(new int[]{0, 1}, new int[]{2, 3}, new int[]{4}), 0);
        assertEquals("刷新后保留当前分组（越界才收敛）", 2, nav.group());
        nav.syncToPlaying();
        assertEquals("重新同步后回到新的播放频道分组", 0, nav.group());
        assertEquals(0, nav.row());
        nav.setGroups(java.util.Arrays.asList("央视频道"),
                java.util.Arrays.asList(new int[]{0, 1}), 1);
        assertEquals("分组减少时下标收敛", 0, nav.group());
        nav.syncToPlaying();
        assertEquals("同步后行号落在播放频道", 1, nav.row());
        nav.setGroups(java.util.Arrays.asList("央视频道"),
                java.util.Arrays.asList(new int[]{0}), 0);
        assertEquals("组内频道减少时行号收敛到末尾", 0, nav.row());
    }

    @Test public void livePageBottomHintAutoHidesAndClockSitsTopRight() throws Exception {
        File view = new File("src/main/java/tv/wanban/arcade/LiveProbeActivity.java");
        if (!view.isFile()) view = new File("../app/src/main/java/tv/wanban/arcade/LiveProbeActivity.java");
        String source = new String(Files.readAllBytes(view.toPath()), StandardCharsets.UTF_8);
        assertTrue("底部操作说明首次进入显示 5 秒后隐藏",
                source.contains("STATUS_HIDE_MS = 5000L")
                        && source.contains("postDelayed(hideStatus, STATUS_HIDE_MS)"));
        assertTrue("右上角时间用黑色半透底",
                source.contains("clockBg.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 55f))"));
        assertTrue("时间文字用白色 text/primary",
                source.contains("clock.setTextColor(UiTokens.Colors.TEXT_PRIMARY)"));
        assertTrue("时钟贴右上角", source.contains("Gravity.TOP | Gravity.END"));
        assertTrue("节目单打开时时钟让位", source.contains("clock.setVisibility(View.GONE)"));
    }

    @Test public void myTabHasDirectLiveEntryWithoutAdb() throws Exception {
        File view = new File("src/main/java/tv/wanban/core/hall/ArcadeView.java");
        if (!view.isFile()) view = new File("../app/src/main/java/tv/wanban/core/hall/ArcadeView.java");
        String arcade = new String(Files.readAllBytes(view.toPath()), StandardCharsets.UTF_8);
        assertTrue("「我的」页头有直播按钮文案", arcade.contains("▶ 直播"));
        assertTrue("直播按钮绘制在「我的」页", arcade.contains("drawLiveHeadButton(c)"));
        assertTrue("直接拉起 LiveProbeActivity，不再靠 adb",
                arcade.contains("LiveProbeActivity.class.getName()"));
        assertTrue("确认键与触摸都走 openLive()", arcade.contains("openLive();return;")
                && arcade.contains("hall.setLiveButtonFocused(true);openLive();"));

        File model = new File("src/main/java/tv/wanban/core/hall/HallModel.java");
        if (!model.isFile()) model = new File("../app/src/main/java/tv/wanban/core/hall/HallModel.java");
        String hallModel = new String(Files.readAllBytes(model.toPath()), StandardCharsets.UTF_8);
        assertTrue("我的页直播入口有独立焦点态", hallModel.contains("boolean liveButtonFocused()"));
    }

    @Test public void hostContainsNoStreamUrls() throws Exception {
        File src = new File("src/main");
        if (!src.isDirectory()) src = new File("../app/src/main");
        assertTrue("src/main not found", src.isDirectory());
        String[] forbidden = {"ali-m-l.cztv.com", "live.gdtv.ah.cn", "gh-proxy.com/raw.githubusercontent.com/vbskycn"};
        for (File file : collect(src)) {
            if (!file.isFile()) continue;
            String name = file.getName();
            if (!(name.endsWith(".java") || name.endsWith(".xml") || name.endsWith(".json"))) continue;
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            for (String host : forbidden) {
                assertFalse("host must not embed stream url: " + file + " -> " + host,
                        text.contains(host));
            }
        }
    }

    private static List<File> collect(File dir) {
        List<File> out = new ArrayList<File>();
        File[] children = dir.listFiles();
        if (children == null) return out;
        for (File child : children) {
            out.add(child);
            if (child.isDirectory()) out.addAll(collect(child));
        }
        return out;
    }
}
