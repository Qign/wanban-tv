package tv.wanban.arcade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.List;

import org.junit.Test;

import tv.wanban.service.market.AppArtwork;

import tv.wanban.core.hall.WeakToast;
import tv.wanban.core.input.PadLayout;
import tv.wanban.service.market.SourceIndex;
import tv.wanban.service.plugin.PadLayoutParser;

/** 0.5.2.7（0.5.2.6 反馈收口）纯逻辑用例：弱提示栈、icon/cover 解析、手柄颜色配置。 */
public class V0527ChangesTest {

    @Test public void weakToastStacksThreeFadesAndExpiresAfterFiveSeconds() {
        WeakToast toast = new WeakToast();
        toast.post("第一条", 0L);
        toast.post("第二条", 100L);
        toast.post("第三条", 200L);
        toast.post("第四条", 300L);
        List<WeakToast.Item> list = toast.visible(400L);
        assertEquals(3, list.size());
        assertEquals("第四条", list.get(0).text);
        assertEquals("第三条", list.get(1).text);
        assertEquals("第二条", list.get(2).text);
        assertEquals(1f, WeakToast.ALPHA_FACTORS[0], 0.001f);
        assertEquals(0.65f, WeakToast.ALPHA_FACTORS[1], 0.001f);
        assertEquals(0.35f, WeakToast.ALPHA_FACTORS[2], 0.001f);

        /* 相同最新文案只续期不叠罗汉：第四条续期到 1000 后，在 t=6000 才过期 */
        toast.post("第四条", 1000L);
        assertEquals(3, toast.visible(1001L).size());
        assertEquals(1, toast.visible(5999L).size());
        assertTrue(toast.hasVisible(5999L));
        assertFalse(toast.hasVisible(6000L));
    }

    @Test public void weakToastIgnoresBlank() {
        WeakToast toast = new WeakToast();
        toast.post("  ", 0L);
        toast.post(null, 0L);
        assertFalse(toast.hasVisible(1L));
    }

    @Test public void sourceIndexResolvesOptionalIconAndCoverUrls() throws Exception {
        String json = "{\"version\":2,\"repo\":\"https://example.com/repo/\",\"base\":\"apps/\","
                + "\"proxy\":\"https://gh-proxy.org/\",\"items\":[{"
                + "\"id\":\"tv.wanban.demo\",\"name\":\"演示\",\"type\":\"app\",\"kind\":\"DEX\","
                + "\"version\":\"0.1.0\",\"apiVersion\":1,\"entry\":\"tv.wanban.demo.App\","
                + "\"file\":\"tv.wanban.demo/0.1.0.wba\",\"size\":100,\"sha256\":\""
                + repeat('a', 64) + "\",\"icon\":\"icons/demo.png\",\"cover\":\"covers/demo.png\"}]}";
        SourceIndex.Item item = SourceIndex.parseSource(json, "src").items.get(0);
        assertEquals("icons/demo.png", item.icon);
        assertEquals("covers/demo.png", item.cover);
        assertEquals("https://gh-proxy.org/https://example.com/repo/icons/demo.png", item.iconUrl);
        assertEquals("https://example.com/repo/icons/demo.png", item.iconUrlFallback);
        assertEquals("https://gh-proxy.org/https://example.com/repo/covers/demo.png", item.coverUrl);
        assertEquals("https://example.com/repo/covers/demo.png", item.coverUrlFallback);
    }

    @Test public void sourceIndexInvalidOrMissingArtworkFallsBackToEmptyUrls() throws Exception {
        String base = "{\"version\":2,\"repo\":\"https://example.com/repo/\",\"base\":\"apps/\","
                + "\"items\":[%s]}";
        String itemTpl = "{\"id\":\"tv.wanban.demo\",\"name\":\"演示\",\"type\":\"app\",\"kind\":\"DEX\","
                + "\"version\":\"0.1.0\",\"apiVersion\":1,\"entry\":\"tv.wanban.demo.App\","
                + "\"file\":\"tv.wanban.demo/0.1.0.wba\",\"size\":100,\"sha256\":\"" + repeat('b', 64) + "\"%s}";
        String none = SourceIndex.parseSource(String.format(base, String.format(itemTpl, "")), "src").items.get(0).coverUrl;
        assertEquals("", none);
        String traversal = SourceIndex.parseSource(
                String.format(base, String.format(itemTpl, ",\"icon\":\"../secret.png\",\"cover\":\"/abs.png\"")), "src")
                .items.get(0).iconUrl;
        assertEquals("", traversal);
    }

    @Test public void padLayoutColorsPerKeyAndGlobalFallback() {
        String json = "{\"version\":2,\"name\":\"配色\",\"color\":\"#2B3548\",\"textColor\":\"#E6ECF2\","
                + "\"styles\":[{\"id\":\"stick\",\"name\":\"左摇杆\",\"mode\":\"stick\",\"elements\":{"
                + "\"a\":{\"anchor\":\"right-bottom\",\"x\":100,\"y\":120,\"size\":80,\"color\":\"#C83E3E\",\"textColor\":\"#fff\"},"
                + "\"b\":{\"anchor\":\"right-bottom\",\"x\":220,\"y\":120,\"size\":80,\"color\":\"not-a-color\"}"
                + "}}],\"switch\":{\"anchor\":\"center-top\",\"x\":0,\"y\":36,\"size\":24,\"color\":\"#112233\"}}";
        List<String> warnings = new java.util.ArrayList<String>();
        PadLayout layout = PadLayoutParser.parse(json, warnings);
        assertNotNull(layout);
        assertEquals(Integer.valueOf(0xFF2B3548), layout.color);
        assertEquals(Integer.valueOf(0xFFE6ECF2), layout.textColor);
        PadLayout.Element a = layout.style(0).element("a");
        assertEquals(Integer.valueOf(0xFFC83E3E), layout.fillColorOf(a));
        assertEquals(Integer.valueOf(0xFFFFFFFF), layout.textColorOf(a));
        PadLayout.Element b = layout.style(0).element("b");
        assertEquals("非法颜色只回退默认色，不影响元素尺寸位置", Float.valueOf(220f), Float.valueOf(b.x));
        assertEquals(Integer.valueOf(0xFF2B3548), layout.fillColorOf(b));
        assertEquals(Integer.valueOf(0xFF112233), layout.fillColorOf(layout.switchElement));
        assertEquals(Integer.valueOf(0xFFE6ECF2), layout.textColorOf(layout.switchElement));
        assertFalse("bad color 有 warning 记录", warnings.isEmpty());
        assertNull(new PadLayout("空", java.util.Collections.<String, PadLayout.Element>emptyMap()).color);
    }

    @Test public void artworkCachePrunesOrphansByActiveUrlWhitelist() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"),
                "wanban-art-prune-" + System.nanoTime());
        assertTrue(dir.mkdirs() || dir.isDirectory());
        try {
            String keepUrl = "https://gh-proxy.org/https://raw.githubusercontent.com/Qign/wanban-apps/main/covers/hextris-v2.jpg";
            String oldUrl = "https://gh-proxy.org/https://raw.githubusercontent.com/Qign/wanban-apps/main/covers/hextris.jpg";
            File keep = new File(dir, md5Name(keepUrl));
            File old = new File(dir, md5Name(oldUrl));
            File orphan = new File(dir, "deadbeef.img");
            File meta = new File(dir, "index.json");
            write(keep, 128); write(old, 128); write(orphan, 128); write(meta, 128);
            AppArtwork.pruneDisk(dir, java.util.Collections.singleton(keepUrl), System.currentTimeMillis());
            assertTrue("当前封面保留", keep.isFile());
            assertTrue("非图片文件不动", meta.isFile());
            assertFalse("旧 URL 孤儿删除", old.exists());
            assertFalse("未知孤儿删除", orphan.exists());
        } finally {
            deleteAll(dir);
        }
    }

    @Test public void artworkCacheCapsDiskAndExpiresOldEntries() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"),
                "wanban-art-cap-" + System.nanoTime());
        assertTrue(dir.mkdirs() || dir.isDirectory());
        try {
            String url = "https://example.com/cover.jpg";
            File fresh = new File(dir, md5Name(url));
            File stale = new File(dir, "stale.img");
            write(fresh, 64); write(stale, 64);
            long now = System.currentTimeMillis();
            assertTrue(stale.setLastModified(now - 31L * 24 * 60 * 60 * 1000L));
            AppArtwork.pruneDisk(dir, java.util.Collections.<String>emptySet(), now);
            assertTrue("近期文件保留", fresh.isFile());
            assertFalse("超 30 天未访问删除", stale.exists());

            write(fresh, 17 * 1024 * 1024);
            AppArtwork.pruneDisk(dir, java.util.Collections.singleton(url), now);
            assertFalse("超 16 MB 容量上限被裁剪", fresh.exists());
        } finally {
            deleteAll(dir);
        }
    }

    private static String md5Name(String url) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("MD5")
                .digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
        return sb.toString() + ".img";
    }

    private static void write(File f, int bytes) throws Exception {
        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
        try { out.write(new byte[bytes]); } finally { out.close(); }
    }

    private static void deleteAll(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) sb.append(c);
        return sb.toString();
    }
}
