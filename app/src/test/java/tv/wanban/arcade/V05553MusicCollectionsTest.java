package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tv.wanban.core.hall.MusicBar;
import tv.wanban.core.hall.MusicPanel;
import tv.wanban.core.hall.MusicPanelFocus;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.market.SourceRules;
import tv.wanban.service.music.MusicLibrary;
import tv.wanban.service.music.MusicPlaylist;
import tv.wanban.service.music.MusicPresets;
import tv.wanban.service.music.MusicQueue;
import tv.wanban.service.music.MusicShelves;
import tv.wanban.service.music.MusicTrack;

import static org.junit.Assert.*;

/**
 * v0.5.5.5：
 * 一、「源 → 歌单 → 歌曲」三层：内置中文电台书架（1 源多个歌单），书架 JSON 解析；
 * 二、停止键：MusicBar 五键，结束播放清空队列并保留收藏，主页入口常驻；
 * 三、大厅音乐面板切歌单（暂停面板只在当前歌单内切上一首 / 下一首）；
 * 四、顶栏焦点：经过态弱化，音乐条按 ↓ 直接落当前页网格首卡。
 */
public class V05553MusicCollectionsTest {

    /* ---------------- 一、三层结构与内置书架 ---------------- */

    @Test public void shelvesPresetIsOnlyBuiltinMusicSource() {
        List<MusicPresets.Bundle> bundles = MusicPresets.bundles();
        assertEquals(1, bundles.size());
        MusicPresets.Bundle shelves = bundles.get(0);
        assertEquals(MusicPresets.ID_SHELVES, shelves.id);
        assertEquals(MusicPresets.PRESET_SHELVES, shelves.uri);
        assertEquals(MusicPresets.NAME_SHELVES, shelves.name);
        assertTrue(shelves.desc.contains("歌单"));
        assertTrue(MusicPresets.SHELVES_INDEX_URL.endsWith("/shelves/index.json"));

        assertTrue(MusicPresets.isPreset(MusicPresets.PRESET_SHELVES));
        assertFalse("旧英文电台直链集合已撤掉", MusicPresets.isPreset("wanban-preset://radio"));
        assertFalse("旧中文播客 RSS 集合已撤掉", MusicPresets.isPreset("wanban-preset://podcast"));
        assertFalse(MusicPresets.isPreset("http://listen.mrg.fm:8060/stream"));
        assertEquals(shelves.id, MusicPresets.bundleFor(MusicPresets.PRESET_SHELVES).id);
        assertEquals(shelves.id, MusicPresets.bundleById(MusicPresets.ID_SHELVES).id);
        assertNull(MusicPresets.bundleById("cmu-preset-radio"));
        assertNull(MusicPresets.bundleFor("http://example.com/a.mp3"));

        /* 内置占位地址不是可添加的用户源地址（弹窗校验仍只收 http/https）。 */
        assertFalse(SourceRules.validate("music", "书架", MusicPresets.PRESET_SHELVES, null, null).ok);
        assertTrue(SourceRules.validate("music", "我那 RSS", "https://example.com/feed.xml", null, null).ok);
    }

    @Test public void sourceStoreMigratesOldPresetsToSingleShelvesSource() throws Exception {
        String store = read("app/src/main/java/tv/wanban/service/market/SourceStore.java");
        assertTrue(store.contains("KEY_MUSIC_SHELVES"));
        assertTrue(store.contains("seedMusicBundles()"));
        assertTrue("旧占位内置源（wanban-preset://）按地址清掉，用户自加源保留",
                store.contains("c.url.startsWith(\"wanban-preset://\") && !MusicPresets.isPreset(c.url)"));
        assertTrue("v0.5.5.1 逐条预设按 id 清掉", store.contains("legacyIds.contains(c.id)"));
        assertTrue("内置源按 MusicPresets.bundles() 写入", store.contains("MusicPresets.bundles()"));
        assertTrue("音乐源类型只列自定义/内置，不混入市场内置源",
                store.contains("else if (SourceRules.TYPE_MARKET.equals(type))"));
    }

    @Test public void shelvesJsonParsesIntoPlaylistsAndTracks() {
        String index = "{\"shelves\":[{\"shelf\":\"华语流行\",\"count\":10},{\"shelf\":\"老歌怀旧\",\"count\":8},"
                + "{\"shelf\":\"\",\"count\":5}],\"version\":\"v1\"}";
        assertTrue(MusicShelves.looksLikeIndex(index));
        List<MusicPlaylist> lists = MusicShelves.parseIndex(index, MusicPresets.SHELVES_INDEX_URL, "cmu-s");
        assertEquals("空名货架跳过", 2, lists.size());
        MusicPlaylist first = lists.get(0);
        assertEquals("华语流行", first.title);
        assertEquals("10 个电台", first.subtitle);
        assertEquals(MusicPlaylist.KIND_SHELF, first.kind);
        assertEquals("cmu-s", first.sourceId);
        assertTrue("货架地址按 UTF-8 百分号转义", first.url.endsWith("/shelves/%E5%8D%8E%E8%AF%AD%E6%B5%81%E8%A1%8C.json"));
        assertEquals(first.id, MusicPlaylist.idFor("cmu-s", first.url));
        assertNotEquals(first.id, lists.get(1).id);
        assertEquals("同索引重复解析 id 稳定",
                first.id, MusicShelves.parseIndex(index, MusicPresets.SHELVES_INDEX_URL, "cmu-s").get(0).id);
        assertTrue(MusicShelves.parseIndex("not json", MusicPresets.SHELVES_INDEX_URL, "cmu-s").isEmpty());

        String shelf = "{\"shelf\":\"华语流行\",\"stations\":["
                + "{\"name\":\"Music Radio 音乐之声\",\"url_resolved\":\"https://ngcdn001.cnr.cn/live/yyzs/index.m3u8\"},"
                + "{\"name\":\"\",\"url\":\"http://a.example/live\"},"
                + "{\"name\":\"坏地址\",\"url_resolved\":\"webview://x\"}"
                + "]}";
        assertTrue(MusicShelves.looksLikeShelf(shelf));
        List<MusicTrack> tracks = MusicShelves.parseShelf(shelf, "cmu-s", "华语流行");
        assertEquals("非法地址跳过", 2, tracks.size());
        assertEquals("Music Radio 音乐之声", tracks.get(0).title);
        assertEquals("https://ngcdn001.cnr.cn/live/yyzs/index.m3u8", tracks.get(0).url);
        assertEquals("HLS 直播流整条当一首曲目，不展开", MusicTrack.DIRECT, tracks.get(0).kind);
        assertEquals("无名台回落到歌单名", "华语流行", tracks.get(1).title);
        assertEquals("cmu-s", tracks.get(1).sourceId);
        assertTrue(MusicShelves.parseShelf("{\"shelves\":[]}", "cmu-s", "x").isEmpty());
    }

    @Test public void providerSplitsPlaylistsAndTracksIntoLayers() throws Exception {
        String p = read("app/src/main/java/tv/wanban/service/music/DirectUrlProvider.java");
        assertTrue("两级解析：先歌单后曲目",
                p.contains("List<MusicPlaylist> playlists(String url") && p.contains("List<MusicTrack> tracks(MusicPlaylist playlist"));
        assertTrue("内置书架预设走真实索引地址", p.contains("MusicPresets.isPreset(u)") && p.contains("loadShelvesIndex(MusicPresets.resolveUrl(u)"));
        assertTrue("书架索引/货架 JSON 解析", p.contains("MusicShelves.parseIndex") && p.contains("MusicShelves.parseShelf"));
        assertTrue("用户可自加书架 index.json", p.contains("MusicShelves.looksLikeShelf(f.text)"));
        assertTrue("HLS 当单条直播流不展开成 m3u", p.contains("MusicParser.isHls(f.text)"));
        assertTrue("RSS 一次解析后复用正文避免二次拉取", p.contains("PENDING.put(p.id, tracks)") && p.contains("PENDING.remove(playlist.id)"));
        String iface = read("app/src/main/java/tv/wanban/service/music/MusicProvider.java");
        assertTrue(iface.contains("List<MusicPlaylist> playlists(") && iface.contains("List<MusicTrack> tracks(MusicPlaylist"));
    }

    @Test public void settingsPageDescribesPlaylistFlow() {
        assertTrue(SettingsPage.sourceMeta("music", false, true, MusicPresets.ID_SHELVES, false).contains("歌单"));
        assertTrue(SettingsPage.sourceMeta("music", false, true, "cmu-abc", false).contains("点行选歌单"));
        assertTrue(SettingsPage.musicSourceStatus(true).contains("点行选歌单"));
        assertTrue(SettingsPage.SRC_SUMMARY_MUSIC.contains("歌单"));
        assertTrue(SettingsPage.SRC_ADD_URL_HINT.contains("index.json"));
    }

    /* ---------------- 二、停止键与 STOPPED 状态 ---------------- */

    @Test public void musicBarHasFiveActionsWithStopAtEnd() {
        assertEquals(5, MusicBar.ACTION_COUNT);
        assertEquals(4, MusicBar.ACTION_STOP);
        assertEquals(MusicBar.ACTION_STOP, MusicBar.ACTION_COUNT - 1);

        MusicTracker t = new MusicTracker();
        t.q.playQueue(t.tracks, 0);
        t.q.onPrepared();
        MusicBar bar = new MusicBar();
        bar.set(t.q.snapshot());
        assertTrue("播放中停止键可用", bar.actionEnabled(MusicBar.ACTION_STOP));
        /* 五键收窄后：BTN_W=64、GAP=8、右距 20 → 按键起点 620-20-352=248，第 5 键中心 248+4*72+32=568 */
        float bp = tv.wanban.core.ui.UiTokens.BOARD_TO_DESIGN;
        assertEquals("停止键在第 5 格", MusicBar.ACTION_STOP,
                bar.buttonAt(568f * bp, 48f * bp, 0f, 0f));
        assertTrue("停止键后面没有多余按键", bar.buttonAt(640f * bp, 48f * bp, 0f, 0f) < 0);
        assertEquals("第 4 格是下一首", MusicBar.ACTION_NEXT, bar.buttonAt(496f * bp, 48f * bp, 0f, 0f));
        assertTrue("曲名区仍留出空间（第 1 键起点 248，标题从 20 起）", 248f - 16f - 20f >= 180f);

        t.q.stop();
        bar.set(t.q.snapshot());
        assertFalse("已停止时停止键置灰", bar.actionEnabled(MusicBar.ACTION_STOP));
        assertFalse("结束后需重新选择歌单", bar.actionEnabled(MusicBar.ACTION_TOGGLE));
    }

    @Test public void endClearsQueueKeepsFavoritesAndRejectsLateCallbacks() {
        MusicTracker t = new MusicTracker();
        t.q.playQueue(t.tracks, 1);
        t.q.favoriteToggle();
        t.q.stop();
        t.q.onPrepared();
        assertFalse(t.q.onCompletion());
        assertFalse(t.q.onError("late"));
        assertEquals(MusicQueue.State.IDLE, t.q.state());
        assertEquals(0, t.q.size());
        assertEquals(-1, t.q.index());
        assertNull(t.q.current());
        assertFalse(t.q.snapshot().hasQueue);
        assertFalse(t.q.resume());
        assertFalse(t.q.toggle());
        assertEquals(1, t.q.favorites().size());
        assertTrue(t.q.playQueue(t.tracks, 1));
        assertTrue(t.q.isFavorite());
        t.q.onPrepared();
        assertEquals(MusicQueue.State.PLAYING, t.q.state());
    }

    @Test public void switchingPlaylistShowsLoadingState() {
        MusicQueue q = new MusicQueue();
        MusicQueue.MusicSnapshot snap = new MusicQueue.MusicSnapshot(MusicQueue.State.PLAYING, "曲目", false, true,
                true, false, true, "", "", -1, 0, false);
        assertEquals("载入歌单中…", snap.withLibrary("", -1, 10, true).statusLine());
        MusicQueue.MusicSnapshot stopped = new MusicQueue.MusicSnapshot(MusicQueue.State.STOPPED, "曲目", true, true,
                true, false, true, "", "", -1, 0, false);
        MusicQueue.MusicSnapshot withLib = stopped.withLibrary("老歌怀旧", 2, 10, false);
        assertEquals("老歌怀旧", withLib.playlistTitle);
        assertEquals(2, withLib.playlistIndex);
        assertEquals(10, withLib.playlistCount);
        assertEquals("已停止", withLib.statusLine());
    }

    @Test public void hubEndsQueueAndReleasesService() throws Exception {
        String hub = read("app/src/main/java/tv/wanban/service/music/MusicHub.java");
        assertTrue("结束播放调用队列 stop", hub.contains("public static void stop(Context context)") && hub.contains("q.stop();"));
        assertTrue("停止后释放播放服务", hub.contains("stopService();"));
        assertTrue("清空入口单独存在", hub.contains("public static void clear(Context context)") && hub.contains("q.clear();"));
        assertTrue("移除源只有当前源匹配才清空", hub.contains("public static void removeSource(Context context, String sourceId)"));
        assertTrue("切歌单入口", hub.contains("public static void playPlaylist(Context context, int index)"));
        assertTrue("源解析出歌单列表", hub.contains("PROVIDER.playlists(url, sourceId, name)"));
        assertTrue("歌单加载曲目", hub.contains("PROVIDER.tracks(playlist, sourceName)"));
        assertTrue("歌单库快照", hub.contains("public static MusicLibrary libraryState()"));

        String svc = read("app/src/main/java/tv/wanban/service/music/MusicService.java");
        assertTrue("停止态写入 MediaSession", svc.contains("PlaybackState.STATE_STOPPED"));
        assertTrue("已停止不再重新挂前台通知", svc.contains("snap.state == MusicQueue.State.PAUSED"));
        assertTrue("停止后立刻再播的交接标记", svc.contains("boolean isStopping()") && svc.contains("stopping = false;"));
        String store = read("app/src/main/java/tv/wanban/service/music/MusicStore.java");
        assertTrue("歌单库持久化（重启后仍可切歌单）",
                store.contains("saveLibrary(") && store.contains("restoreLibrary()") && store.contains("KEY_LIBRARY"));
    }

    /* ---------------- 三、大厅音乐面板切歌单 / 暂停面板只管当前歌单 ---------------- */

    @Test public void longPlaylistUsesOnePressToSwitchAreasAndRestoresFocus() {
        MusicTracker t = new MusicTracker();
        t.q.playQueue(t.tracks, 0);
        t.q.onPrepared();
        MusicLibrary lib = shelvesLibrary(120, 3);
        MusicPanel panel = new MusicPanel();
        panel.open(t.q.snapshot(), lib);
        assertTrue(panel.visible());
        assertEquals(MusicPanel.ZONE_BAR, panel.zone());
        assertEquals(120 + MusicBar.ACTION_COUNT + 2, panel.count());
        assertTrue(panel.move(1, 0));
        panel.focusPlaylist(99);
        int scroll = panel.firstVisibleRow();
        assertTrue(scroll > 0);
        assertEquals(99, panel.activatePlaylist());
        assertTrue(panel.move(-1, 0));
        assertEquals(MusicBar.ACTION_TOGGLE, panel.selected());
        assertTrue("first track skips disabled previous", panel.move(0, 1));
        assertEquals(MusicBar.ACTION_NEXT, panel.selected());
        assertTrue(panel.move(1, 0));
        assertEquals(99, panel.playlistSelected());
        assertEquals(scroll, panel.firstVisibleRow());
        assertTrue(panel.move(-1, 0));
        assertEquals(MusicBar.ACTION_NEXT, panel.selected());
        panel.update(t.q.snapshot(), new MusicLibrary(lib.playlists, 5, true, "cmu-s", "书架"));
        assertTrue(panel.loading());
        assertEquals(99, panel.playlistSelected());
        t.q.stop();
        panel.update(t.q.snapshot(), lib);
        assertTrue(panel.visible());
        assertEquals(120, panel.playlistCount());
        assertEquals(MusicPanel.ZONE_PLAYLISTS, panel.zone());
    }

    @Test public void emptyPanelKeepsEntrySourcesAndManagementReachable() {
        MusicPanel panel = new MusicPanel();
        MusicQueue q = new MusicQueue();
        panel.open(q.snapshot(), MusicLibrary.empty());
        assertTrue(panel.visible());
        assertEquals(MusicPanel.ZONE_MANAGE, panel.zone());
        assertFalse(panel.move(-1, 0));
        assertEquals("♪  音乐", panel.bar().compactLabel());
        panel.setSources(Arrays.asList(new MusicPanel.Source("cmu-s", "源", "https://example.com/index.json")));
        panel.open(q.snapshot(), MusicLibrary.empty());
        assertEquals(MusicPanel.ZONE_SOURCE, panel.zone());
        panel.showSources();
        assertTrue(panel.sourcesVisible());
        assertEquals("cmu-s", panel.source(panel.activatePlaylist()).id);
        assertTrue(panel.backToPlaylists());
        assertFalse(panel.sourcesVisible());
        assertTrue(panel.focusIndex(panel.manageButtonIndex()));
        assertEquals(MusicPanel.ZONE_MANAGE, panel.zone());
        panel.update(q.snapshot(), shelvesLibrary(14, -1));
        panel.focusPlaylist(10);
        assertEquals(10, panel.activatePlaylist());
        panel.setSources(new ArrayList<MusicPanel.Source>());
        panel.update(q.snapshot(), shelvesLibrary(14, -1));
        assertEquals(0, panel.playlistCount());
        assertEquals(MusicPanel.ZONE_MANAGE, panel.zone());
    }

    @Test public void musicPanelFocusRoutesPlaylistSwitchAndStop() {
        MusicTracker t = new MusicTracker();
        t.q.playQueue(t.tracks, 0);
        t.q.onPrepared();
        MusicPanel panel = new MusicPanel();
        panel.open(t.q.snapshot(), shelvesLibrary(4, 1));
        final int[] playlistActivated = {-1};
        final int[] actionActivated = {-1};
        final int[] dismissed = {0};
        MusicPanelFocus focus = new MusicPanelFocus(panel, new MusicPanelFocus.Host() {
            @Override public void activateMusicAction(int action) { actionActivated[0] = action; }
            @Override public void activatePlaylist(int index) { playlistActivated[0] = index; }
            @Override public void dismissMusicPanel() { dismissed[0]++; }
            @Override public void changed() { }
        });
        assertEquals(4 + MusicBar.ACTION_COUNT + 2, focus.count());
        assertEquals(4 + MusicBar.ACTION_TOGGLE, focus.focus());
        focus.focus(1);
        assertTrue(focus.move(0, 1));
        assertEquals(2, focus.focus());
        assertTrue("OK 切歌单", focus.activate(focus.focus()));
        assertEquals(2, playlistActivated[0]);
        assertEquals("切歌单不触发控制键", -1, actionActivated[0]);

        focus.focus(4 + MusicBar.ACTION_STOP);
        assertEquals(4 + MusicBar.ACTION_STOP, focus.focus());
        assertTrue("OK 停止", focus.activate(focus.focus()));
        assertEquals(MusicBar.ACTION_STOP, actionActivated[0]);

        assertTrue(focus.back());
        assertEquals(1, dismissed[0]);
    }

    @Test public void sourcePickerRoutesWithoutPlayingAndBackRestoresDirectory() {
        MusicPanel panel = new MusicPanel();
        MusicQueue q = new MusicQueue();
        panel.setSources(Arrays.asList(new MusicPanel.Source("cmu-s", "书架", "https://example.com/index.json")));
        panel.open(q.snapshot(), shelvesLibrary(14, -1));
        panel.focusPlaylist(9);
        final int[] source = {-1}, playlist = {-1}, managed = {0}, dismissed = {0};
        MusicPanelFocus focus = new MusicPanelFocus(panel, new MusicPanelFocus.Host() {
            @Override public void activateMusicAction(int action) { fail("no playback command while browsing"); }
            @Override public void activatePlaylist(int index) { playlist[0] = index; }
            @Override public void activateSource(int index) { source[0] = index; }
            @Override public void manageMusicSources() { managed[0]++; }
            @Override public void dismissMusicPanel() { dismissed[0]++; }
            @Override public void changed() { }
        });
        assertTrue(focus.activate(panel.sourceButtonIndex()));
        assertTrue(panel.sourcesVisible());
        assertTrue(focus.activate(0));
        assertEquals(0, source[0]);
        assertEquals(-1, playlist[0]);
        assertFalse(q.snapshot().hasQueue);
        assertTrue(focus.back());
        assertFalse(panel.sourcesVisible());
        assertEquals(9, panel.playlistSelected());
        assertEquals(0, dismissed[0]);
        assertTrue(focus.activate(panel.manageButtonIndex()));
        assertEquals(1, managed[0]);
        assertTrue(focus.back());
        assertEquals(1, dismissed[0]);
    }

    /* ---------------- 四、大厅接线与顶栏选中样式 ---------------- */

    @Test public void arcadeWiresPlaylistPanelStopAndFocusStyle() throws Exception {
        String arcade = read("app/src/main/java/tv/wanban/core/hall/ArcadeView.java");
        assertTrue("面板每帧带歌单库刷新", arcade.contains("musicPanel.update(MusicHub.snapshot(getContext()), MusicHub.libraryState())"));
        assertTrue("打开面板带歌单库", arcade.contains("musicPanel.open(snap, lib)"));
        assertTrue("歌单切换落 MusicHub.playPlaylist", arcade.contains("MusicHub.playPlaylist(getContext(), index)"));
        assertTrue("音乐面板五键含停止", arcade.contains("case MusicBar.ACTION_STOP:") && arcade.contains("MusicHub.stop(getContext())"));
        assertTrue("暂停面板音乐条停止", arcade.contains("case PauseDialog.RESULT_MUSIC_STOP:"));
        assertTrue("焦点在音乐条时顶栏 tab 不画焦点框",
                arcade.contains("!hall.searchFocused() && !hall.musicFocused()"));
        assertTrue("v0.5.5.5：主色字与下划线只属于当前页 tab，经过态只画浮起底 + 描边",
                arcade.contains("boolean selected = on;") && !arcade.contains("boolean highlight = on || focused"));

        String hall = read("app/src/main/java/tv/wanban/core/hall/HallModel.java");
        assertTrue("音乐条按 ↓ 落当前页首卡", hall.contains("boolean fromMusic = musicFocused;") && hall.contains("card = 0;"));

        String pause = read("app/src/main/java/tv/wanban/core/hall/PauseDialog.java");
        assertTrue("暂停面板不切歌单：无歌单相关入口", !pause.contains("playPlaylist") && !pause.contains("MusicPlaylist"));
        String pauseFocus = read("app/src/main/java/tv/wanban/core/hall/PauseDialogFocus.java");
        assertTrue("暂停面板焦点 = 九宫格 + 音乐条五键", pauseFocus.contains("MusicBar.ACTION_COUNT"));
    }

    /* ---------------- 辅助 ---------------- */

    private static final class MusicTracker {
        final MusicQueue q = new MusicQueue();
        final List<MusicTrack> tracks = Arrays.asList(
                new MusicTrack("cmu-s", "曲目一", "http://a.com/1.mp3", MusicTrack.DIRECT, ""),
                new MusicTrack("cmu-s", "曲目二", "http://a.com/2.mp3", MusicTrack.DIRECT, ""));
    }

    private static MusicLibrary shelvesLibrary(int count, int current) {
        List<MusicPlaylist> list = new ArrayList<MusicPlaylist>();
        String[] names = {"华语流行", "全球热门", "老歌怀旧", "爵士", "古典", "电子", "摇滚", "轻音乐", "儿歌", "助眠"};
        for (int i = 0; i < count; i++) {
            String name = names[i % names.length] + (i >= names.length ? i : "");
            String url = MusicShelves.resolveShelfUrl(MusicPresets.SHELVES_INDEX_URL, name);
            list.add(new MusicPlaylist(MusicPlaylist.idFor("cmu-s", url), "cmu-s", name, "10 个电台", url,
                    MusicPlaylist.KIND_SHELF));
        }
        return new MusicLibrary(list, current, false, "cmu-s", MusicPresets.NAME_SHELVES);
    }

    private static String read(String path) throws Exception {
        String stripped = path.startsWith("app/") ? path.substring(4) : path;
        for (String base : new String[] {"", "app/"}) {
            File f = new File(base + stripped);
            if (f.isFile()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        }
        throw new IllegalStateException("找不到源文件：" + path);
    }
}
