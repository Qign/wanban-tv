package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import tv.wanban.core.hall.MarketLayout;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.cache.StorageCache;
import tv.wanban.service.live.LiveProbeConfig;
import tv.wanban.service.rom.RomEntry;

import static org.junit.Assert.*;

/**
 * v0.5.4.2 测试包：源管理左右切页签、直播只放行 m3u8/mp4、FC 双源合并去重与关源联动、
 * 存储与缓存清理、小应用原地更新回写注册表、详情页简介 200 字。
 */
public class V0542ChangesTest {

    /* ---------------- 一、存储与缓存（StorageCache） ---------------- */

    @Test public void storageCacheSummarizesAndClearsOnlyCaches() throws Exception {
        File root = Files.createTempDirectory("wanban-cache-test").toFile();
        File files = new File(root, "files");
        File art = new File(new File(files, "market"), "art");
        assertTrue(art.mkdirs());
        write(new File(art, "a.img"), 300);
        write(new File(art, "b.img"), 200);
        write(new File(files, "market/index.json"), 120);
        write(new File(files, "market/fc-rom.json"), 80);
        write(new File(files, "market/notes.txt"), 50);
        File live = new File(new File(files, "live"), "iptv.m3u");
        assertTrue(live.getParentFile().mkdirs());
        write(live, 60);
        File rom = new File(files, "nes/rom/game.nes");
        assertTrue(rom.getParentFile().mkdirs());
        write(rom, 90);

        long[] sizes = StorageCache.summary(files);
        assertEquals(StorageCache.COUNT, sizes.length);
        assertEquals(500L, sizes[StorageCache.IMAGES]);
        assertEquals(200L, sizes[StorageCache.INDEXES]);
        assertEquals(60L, sizes[StorageCache.LIVE]);
        assertEquals(760L, StorageCache.total(sizes));
        assertEquals(0L, StorageCache.total(null));

        long[] before = StorageCache.clearAll(files);
        assertEquals(760L, StorageCache.total(before));
        long[] after = StorageCache.summary(files);
        assertEquals(0L, StorageCache.total(after));
        assertFalse("图片缓存已清空", art.listFiles() != null && art.listFiles().length > 0);
        assertFalse("清单 json 已清空", new File(files, "market/index.json").exists());
        assertFalse("节目单缓存已删", live.exists());
        assertTrue("非缓存文件保留", new File(files, "market/notes.txt").isFile());
        assertTrue("已下载 ROM 不受影响", rom.isFile());
    }

    @Test public void storageCacheFormatMatchesSizeHint() {
        assertEquals("0K", StorageCache.format(0));
        assertEquals("0K", StorageCache.format(-1));
        assertEquals("12K", StorageCache.format(12L * 1024));
        assertEquals("1M", StorageCache.format(1048576L));
        assertEquals("1.3M", StorageCache.format(1363148L));
        assertEquals(3, StorageCache.LABELS.length);
        assertEquals(3, StorageCache.DESCS.length);
    }

    @Test public void settingsPageStorageRowCopyAndNotAToggle() {
        assertEquals(2, SettingsPage.HOME_ROW_STORAGE);
        assertEquals(4, SettingsPage.HOME_ROW_COUNT);
        assertEquals("存储与缓存", SettingsPage.STORAGE_TITLE);
        assertEquals("查看占用并清理图片、清单与直播缓存", SettingsPage.STORAGE_DESC);
        assertEquals("清理缓存", SettingsPage.STORAGE_CLEAR_LABEL);
        assertEquals("关闭", SettingsPage.STORAGE_CLOSE_LABEL);
        assertEquals("暂无可清理的缓存", SettingsPage.STORAGE_EMPTY_HINT);
        assertFalse("存储与缓存是弹窗行，不是开关", SettingsPage.homeRowToggle(SettingsPage.HOME_ROW_STORAGE));
        assertTrue(SettingsPage.homeRowToggle(0));
    }

    /* ---------------- 二、FC 多源合并 / 去重与市场筛选 ---------------- */

    @Test public void marketEntryBelongsToAnyMergedSource() {
        MarketLayout.Entry merged = new MarketLayout.Entry("nes-1", "fc-rom1", "ACT", false,
                new String[] {"fc-rom1", "fc-rom"});
        assertTrue("精选源内可见", merged.inSource("fc-rom1"));
        assertTrue("全量源内也可见（去重后同一 id）", merged.inSource("fc-rom"));
        assertFalse("其他市场源不命中", merged.inSource("wanban-apps"));
        MarketLayout.Entry single = new MarketLayout.Entry("nes-2", "fc-rom", "ACT", false);
        assertTrue("单源条目回退 sourceId", single.inSource("fc-rom"));
        assertFalse(single.inSource("fc-rom1"));
    }

    @Test public void builtinSourcesDeclareTwoFcSourcesWithCompactDefault() throws Exception {
        String json = read("app/src/main/assets/market/sources.json").replaceAll("\\s+", "");
        int pick = json.indexOf("\"id\":\"fc-rom1\"");
        int full = json.indexOf("\"id\":\"fc-rom\"");
        assertTrue("内置精选 FC 源", pick > 0);
        assertTrue("内置全量 FC 源", full > pick);
        String pickBlock = json.substring(pick, full);
        String fullBlock = json.substring(full);
        assertTrue("精选带 default", pickBlock.contains("\"default\":false"));
        assertTrue("精选默认启用", pickBlock.contains("\"enabled\":false"));
        assertTrue("精选清单地址", pickBlock.contains("fc-rom1.json"));
        assertFalse("全量默认不勾选 default", fullBlock.contains("\"default\":true"));
        assertTrue("全量默认关闭", fullBlock.contains("\"enabled\":false"));
        assertTrue("全量清单地址", fullBlock.contains("fc-rom.json"));
        assertTrue("玩伴小应用源仍在", json.contains("\"id\":\"wanban-apps\""));
    }

    @Test public void romEntryTracksSourceMembership() {
        RomEntry entry = new RomEntry("demo", "示例", "demo.nes", 1024, "ACT", 1990);
        assertEquals("", entry.sourceId);
        assertTrue(entry.sourceIds.isEmpty());
        entry.sourceId = "fc-rom1";
        entry.sourceIds.add("fc-rom1");
        entry.sourceIds.add("fc-rom");
        assertEquals("fc-rom1", entry.sourceId);
        assertEquals(2, entry.sourceIds.size());
    }

    /* ---------------- 三、输入声明回写（GameRegistry） ---------------- */

    @Test public void registryUpsertRefreshesSpecAndRemoveDropsEntry() {
        GameRegistry registry = GameRegistry.get();
        String id = "tv.wanban.test.v0542";
        try {
            GameMetadata oldMeta = new GameMetadata(id, GameMetadata.KIND_APP, "旧版小应用", "图",
                    GameMetadata.DEV_REMOTE | GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_CENTERED,
                    GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM, null, null);
            InputSpec oldSpec = InputSpec.builder(id).actions(InputActions.MOVE_UP, InputActions.CONFIRM).build();
            registry.upsert(oldMeta, oldSpec);
            int size = registry.size();
            assertFalse("旧清单没有 menu", registry.spec(id).hasAction(InputActions.MENU));

            GameMetadata newMeta = new GameMetadata(id, GameMetadata.KIND_APP, "新版小应用", "图",
                    GameMetadata.DEV_REMOTE | GameMetadata.DEV_GAMEPAD, GameMetadata.LAYOUT_CENTERED,
                    GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM, null, null);
            InputSpec newSpec = InputSpec.builder(id)
                    .actions(InputActions.MOVE_UP, InputActions.CONFIRM, InputActions.MENU).build();
            registry.upsert(newMeta, newSpec);
            assertEquals("同 id 原地替换不追加", size, registry.size());
            assertEquals("新版小应用", registry.find(id).name);
            assertTrue("原地更新后新增 menu 生效", registry.spec(id).hasAction(InputActions.MENU));

            assertTrue(registry.remove(id));
            assertNull("移除后 find 不到", registry.find(id));
            assertNull("移除后无输入声明", registry.spec(id));
            assertFalse("重复移除返回 false", registry.remove(id));
            assertEquals(size - 1, registry.size());
        } finally {
            registry.remove(id);
        }
    }

    /* ---------------- 四、直播源只放行 m3u8 / mp4 ---------------- */

    @Test public void liveParseM3uDropsWebviewAndKeepsMp4() {
        String m3u = "#EXTM3U\n"
                + "电影,#genre#\n"
                + "网页台,webview://https://example.com/live\n"
                + "点播台,https://a.com/on-demand.mp4\n"
                + "直播台,https://a.com/live.m3u8\n"
                + "坏地址,http://a.com/index.html\n";
        java.util.List<String> warnings = new java.util.ArrayList<String>();
        List<LiveProbeConfig.Channel> channels = LiveProbeConfig.parseM3u(m3u, warnings);
        assertEquals(2, channels.size());
        assertEquals("https://a.com/on-demand.mp4", channels.get(0).url);
        assertEquals("https://a.com/live.m3u8", channels.get(1).url);
        assertEquals("被跳过的 2 条（webview / html）都记 warning", 2, warnings.size());
    }

    @Test public void liveConfigKeepsWebViewHelpersButNeverTriggers() throws Exception {
        String config = read("app/src/main/java/tv/wanban/service/live/LiveProbeConfig.java");
        assertTrue("webview 前缀工具保留", config.contains("isWebViewUrl") && config.contains("stripWebViewPrefix"));
        String parse = methodBody(config, "public static List<Channel> parseM3u(");
        assertTrue("解析只放行流地址", parse.contains("if (!isStreamUrl(rawUrl))"));
        assertFalse("解析阶段不再构造 webview 频道", parse.contains("isWebViewUrl(rawUrl)"));
        assertFalse("genre 行不再置 web=true", parse.contains("web = true"));
    }

    /* ---------------- 五、宿主源码接线（v0.5.4.2） ---------------- */

    @Test public void sourceManagementSwitchesTabsWithLeftRight() throws Exception {
        String screen = read("app/src/main/java/tv/wanban/core/settings/SettingsScreen.java");
        String move = methodBody(screen, "private boolean moveHome(");
        int branch = move.indexOf("if (category == SettingsPage.CATEGORY_SOURCES) return moveSourceFocus(dx, dy);");
        int back = move.indexOf("focus = category;");
        assertTrue("源管理分类先交给 moveSourceFocus", branch > 0);
        assertTrue("不被「左键回左栏」分支提前截走", back > branch);
        assertTrue("存储与缓存弹窗", screen.contains("drawStoragePopup(c)") && screen.contains("openStoragePopup()"));
        assertTrue("清理调用 StorageCache", screen.contains("StorageCache.clearAll(context.getFilesDir())"));
        assertTrue("清理图片内存缓存", screen.contains("artwork().clearMemory()"));
    }

    @Test public void marketAndRomLibraryStayWiredToSources() throws Exception {
        String sources = read("app/src/main/java/tv/wanban/service/market/MarketSources.java");
        assertTrue("多 FC 源列表", sources.contains("public java.util.List<Source> fcSources()"));
        String store = read("app/src/main/java/tv/wanban/service/market/SourceStore.java");
        assertTrue("内置源布尔覆盖", store.contains("builtinOverrides"));
        assertTrue("启停变化联动 RomLibrary", store.contains("rom.syncSources()"));
        String rom = read("app/src/main/java/tv/wanban/service/rom/RomLibrary.java");
        assertTrue("多源取用", rom.contains("fcSources()"));
        assertTrue("合并去重", rom.contains("rebuildMerged()"));
        assertTrue("源变更同步", rom.contains("public synchronized void syncSources()"));
        assertTrue("关源摘掉未下载注册", rom.contains("registry.remove(meta.id)"));
        assertTrue("已下载记录独立于源", rom.contains("installed.json") && rom.contains("isLocalOnly("));
        String view = read("app/src/main/java/tv/wanban/core/hall/ArcadeView.java");
        String mine = methodBody(view, "private String[] hallMineIds()");
        assertTrue("我的页使用独立的个人库状态", mine.contains("personal.mineIds(")
                && mine.contains("this::isInstalledEntry") && mine.contains("hall.favorites()"));
        assertTrue("市场按源筛选用成员集合", view.contains("e.inSource(marketSourceId)"));
        assertTrue("源变更后刷新大厅", view.contains("ensureSourcesFresh()"));
    }

    @Test public void installedAppUpdateWritesBackMetadata() throws Exception {
        String lib = read("app/src/main/java/tv/wanban/service/apps/AppLibrary.java");
        String apply = methodBody(lib, "private void applyInstalled(");
        assertTrue("更新落账后回写注册表", apply.contains("ensureMetadata(item.id, item)"));
        String meta = methodBody(lib, "private void ensureMetadata(String id, SourceIndex.Item item)");
        assertFalse("不再因已注册而早退", meta.contains("GameRegistry.get().find(id) != null"));
    }

    @Test public void detailIntroAllows200CharsAndGrowsWithLines() throws Exception {
        String view = read("app/src/main/java/tv/wanban/core/hall/ArcadeView.java");
        assertTrue("简介上限 200 字", view.contains("DETAIL_INTRO_MAX_CHARS = 200"));
        assertTrue("简介折行工具", view.contains("detailIntroLines(detailIntroText(id)"));
        String wrap = methodBody(view, "private java.util.List<String> detailIntroLines(");
        assertTrue("超 200 字截断并省略", wrap.contains("…"));
        String chips = methodBody(view, "private void drawDetailMetaIntroChips(");
        assertTrue("卡片高度随行数增长", chips.contains("introStep") && chips.contains("introPadTop"));
        assertTrue("输入方式行跟随卡片下移", chips.contains("rowY = cy + ch"));
        assertFalse("旧固定三行折行已移除", view.contains("drawWrappedDetail("));
    }

    /* ---------------- 工具 ---------------- */

    private static void write(File file, int bytes) throws Exception {
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(new byte[bytes]);
        } finally {
            out.close();
        }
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
