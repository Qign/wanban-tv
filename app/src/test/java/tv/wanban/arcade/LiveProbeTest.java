package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import tv.wanban.service.live.LiveProbeConfig;

/** 直播验证清单的解析与「宿主不内置 m3u8 流地址」边界守门。 */
public final class LiveProbeTest {

    private static final String SAMPLE = "{"
            + "\"version\":1,"
            + "\"items\":["
            + "{\"id\":\"a\",\"name\":\"A\",\"url\":\"http://example.invalid/live.m3u8\"},"
            + "{\"id\":\"b\",\"name\":\"B\",\"url\":\"https://example.invalid/l.m3u8?token=1\"},"
            + "{\"id\":\"bad1\",\"name\":\"C\",\"url\":\"https://example.invalid/live.flv\"},"
            + "{\"id\":\"bad2\",\"name\":\"\",\"url\":\"https://example.invalid/live.m3u8\"},"
            + "{\"id\":\"a\",\"name\":\"Dup\",\"url\":\"https://example.invalid/other.m3u8\"}"
            + "]}";

    @Test public void manifestPointsToDistributionRepoOnly() {
        assertTrue(LiveProbeConfig.MANIFEST_URL.contains("Qign/wanban-apps/main/live-probe.json"));
        assertTrue(LiveProbeConfig.PROXY_URL.contains("Qign/wanban-apps/main/live-probe.json"));
        assertFalse(LiveProbeConfig.MANIFEST_URL.toLowerCase(java.util.Locale.US).contains(".m3u8"));
        assertFalse(LiveProbeConfig.PROXY_URL.toLowerCase(java.util.Locale.US).contains(".m3u8"));
    }

    @Test public void parseSkipsBadRows() throws Exception {
        List<String> warnings = new ArrayList<String>();
        List<LiveProbeConfig.Channel> channels = LiveProbeConfig.parse(SAMPLE, warnings);
        assertEquals(2, channels.size());
        assertEquals("a", channels.get(0).id);
        assertEquals("http://example.invalid/live.m3u8", channels.get(0).url);
        assertEquals("b", channels.get(1).id);
        assertEquals(3, warnings.size());
    }

    @Test public void versionMismatchRejected() {
        try {
            LiveProbeConfig.parse("{\"version\":2,\"items\":[]}", new ArrayList<String>());
            org.junit.Assert.fail("expected ParseException");
        } catch (tv.wanban.service.market.MiniJson.ParseException expected) {
            assertTrue(expected.getMessage().contains("version"));
        }
    }

    @Test public void urlGuard() {
        assertTrue(LiveProbeConfig.isM3u8Url("http://example.invalid/a/b.m3u8"));
        assertTrue(LiveProbeConfig.isM3u8Url("https://example.invalid/a.m3u8?k=v&t=1"));
        assertTrue(LiveProbeConfig.isM3u8Url("HTTPS://EXAMPLE.INVALID/A.M3U8"));
        assertFalse(LiveProbeConfig.isM3u8Url("ftp://example.invalid/a.m3u8"));
        assertFalse(LiveProbeConfig.isM3u8Url("https://example.invalid/a.flv"));
        assertFalse(LiveProbeConfig.isM3u8Url("https://example.invalid/a.m3u8.txt"));
        assertFalse(LiveProbeConfig.isM3u8Url(null));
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
