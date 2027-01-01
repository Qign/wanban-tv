package tv.wanban.arcade;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import tv.wanban.core.hall.MusicBar;
import tv.wanban.core.hall.PauseDialog;
import tv.wanban.core.hall.PauseDialogFocus;
import tv.wanban.core.settings.SettingsPage;
import tv.wanban.service.market.SourceRules;
import tv.wanban.service.music.MusicParser;
import tv.wanban.service.music.MusicPresets;
import tv.wanban.service.music.MusicQueue;
import tv.wanban.service.music.MusicTrack;

import static org.junit.Assert.*;

/**
 * v0.5.5.1 本地验证包：直链解析、状态机、暂停面板 MusicBar 槽位、音乐源规则与验证清单。
 */
public class V05551MusicDirectTest {

    /* ---------------- 一、声明式解析（.m3u / 播客 RSS） ---------------- */

    @Test public void parseM3uKeepsExtinfTitlesAndResolvesRelativeUrls() {
        String m3u = "#EXTM3U\n"
                + "#EXTINF:128,Lounge Jazz\n"
                + "http://example.com/live\n"
                + "#EXTINF:192,My Song\n"
                + "song.mp3\n"
                + "# comment\n"
                + "\n"
                + "webview://https://example.com/page\n";
        List<MusicTrack> tracks = MusicParser.parse(m3u, "https://cdn.example.com/list/a.m3u",
                "cm-1", "列表", MusicTrack.M3U);
        assertEquals(2, tracks.size());
        assertEquals("Lounge Jazz", tracks.get(0).displayTitle());
        assertEquals("http://example.com/live", tracks.get(0).url);
        assertEquals("My Song", tracks.get(1).title);
        assertEquals("https://cdn.example.com/list/song.mp3", tracks.get(1).url);
    }

    @Test public void parseRssTakesEnclosureMp3Urls() {
        String rss = "<?xml version=\"1.0\"?><rss><channel>"
                + "<item><title>EP01</title><enclosure url=\"https://v.example.com/a.mp3\" type=\"audio/mpeg\" /></item>"
                + "<item><title><![CDATA[EP02 &amp; Friends]]></title>"
                + "<enclosure url='https://v.example.com/b.mp3?x=1&amp;y=2' type='audio/mpeg' /></item>"
                + "<item><title>无音频</title></item>"
                + "</channel></rss>";
        assertEquals(MusicTrack.RSS, MusicParser.detect(rss));
        List<MusicTrack> tracks = MusicParser.parse(rss, "", "cmu-rss", "播客", MusicTrack.RSS);
        assertEquals(2, tracks.size());
        assertEquals("EP01", tracks.get(0).title);
        assertEquals("https://v.example.com/a.mp3", tracks.get(0).url);
        assertEquals("EP02 & Friends", tracks.get(1).title);
        assertEquals("https://v.example.com/b.mp3?x=1&y=2", tracks.get(1).url);
        assertNotEquals(tracks.get(0).key(), tracks.get(1).key());
    }

    @Test public void detectDistinguishesAudioUriFromMarkup() {
        assertEquals(MusicTrack.DIRECT, MusicParser.detect("http://listen.mrg.fm:8060/stream"));
        assertEquals(MusicTrack.RSS, MusicParser.detect("<?xml version=\"1.0\"?><rss/>"));
        assertEquals(MusicTrack.M3U, MusicParser.detect("#EXTM3U\nhttp://a.com/1.mp3"));
        assertTrue(MusicParser.isPlayableUrl("http://a.com/live"));
        assertTrue(MusicParser.isPlayableUrl("https://a.com/x.mp3"));
        assertFalse(MusicParser.isPlayableUrl("webview://https://a.com"));
    }

    /* ---------------- 二、MusicQueue 状态机 ---------------- */

    @Test public void queueStateMachineFollowsEvaluationContract() {
        MusicQueue q = new MusicQueue();
        assertEquals(MusicQueue.State.IDLE, q.state());
        assertFalse(q.toggle());

        MusicTrack a = new MusicTrack("s1", "A", "https://a.com/a.mp3", MusicTrack.DIRECT, "");
        MusicTrack b = new MusicTrack("s1", "B", "https://a.com/b.mp3", MusicTrack.DIRECT, "");
        assertTrue(q.playQueue(Arrays.asList(a, b), 0));
        assertEquals(MusicQueue.State.RESOLVING, q.state());
        q.onPrepared();
        assertEquals(MusicQueue.State.PLAYING, q.state());
        assertTrue(q.toggle());
        assertEquals(MusicQueue.State.PAUSED, q.state());
        assertTrue(q.toggle());
        assertEquals("恢复后重新解析/缓冲，不假装已就绪", MusicQueue.State.RESOLVING, q.state());
        q.onPrepared();
        assertEquals(MusicQueue.State.PLAYING, q.state());

        assertTrue(q.favoriteToggle());
        assertTrue(q.isFavorite());
        assertFalse(q.favoriteToggle());
        assertFalse(q.isFavorite());

        assertTrue(q.next());
        assertEquals("手动下一首", b.url, q.current().url);
        q.onPrepared();
        assertFalse("队尾不循环", q.next());
        assertEquals(MusicQueue.State.PLAYING, q.state());
        assertFalse("队尾播完停在 IDLE，不循环", q.onCompletion());
        assertEquals(MusicQueue.State.IDLE, q.state());
    }

    @Test public void threeConsecutiveErrorsEnterErrorWithoutInfiniteRetry() {
        MusicQueue q = new MusicQueue();
        List<MusicTrack> list = new ArrayList<MusicTrack>();
        for (int i = 0; i < 4; i++) {
            list.add(new MusicTrack("s", "T" + i, "http://a.com/" + i, MusicTrack.DIRECT, ""));
        }
        q.playQueue(list, 0);
        assertTrue(q.onError("err1"));
        assertEquals(1, q.index());
        assertTrue(q.onError("err2"));
        assertEquals(2, q.index());
        assertFalse("连续 3 次失败进入 ERROR", q.onError("err3"));
        assertEquals(MusicQueue.State.ERROR, q.state());
        assertTrue(q.snapshot().error());
    }

    @Test public void timeoutFailStopsQueueWithoutAutoSkipping() {
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        MusicTrack b = new MusicTrack("s", "B", "http://a.com/b.mp3", MusicTrack.DIRECT, "");
        q.playQueue(Arrays.asList(a, b), 0);
        q.fail("音频流响应超时，已停止播放");
        assertEquals("超时直接进 ERROR", MusicQueue.State.ERROR, q.state());
        assertEquals("不自动换台", 0, q.index());
        assertEquals("音频流响应超时，已停止播放", q.snapshot().statusLine());
    }

    @Test public void audioFocusLossPausesAndMusicSwitchIsIndependent() {
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        q.playQueue(Arrays.asList(a), 0);
        q.onPrepared();
        q.onAudioFocusLost();
        assertEquals(MusicQueue.State.PAUSED, q.state());
        assertTrue(q.resume());
        q.setMusicOn(false);
        assertEquals(MusicQueue.State.PAUSED, q.state());
        assertFalse(q.resume());
        q.setMusicOn(true);
        assertEquals("重新开启不自动续播，等用户动作", MusicQueue.State.PAUSED, q.state());
    }

    @Test public void restorePausedKeepsQueueButDoesNotAutoPlay() {
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        q.restorePaused(Arrays.asList(a), 0);
        assertEquals(MusicQueue.State.PAUSED, q.state());
        assertEquals(1, q.size());
        assertTrue(q.snapshot().hasQueue);
        assertEquals("未播放 · 按播放开始",
                new MusicQueue.MusicSnapshot(MusicQueue.State.IDLE, "", false, true, false, false, false, "").statusLine());
    }

    /* ---------------- 三、暂停面板 MusicBar 槽位（D-067） ---------------- */

    @Test public void pauseDialogKeepsNineGridCellsAndAddsMusicBarSlot() {
        PauseDialog dialog = new PauseDialog();
        dialog.open();
        assertEquals("九宫格仍为 9 格", 9, PauseDialog.CELLS);
        assertEquals(PauseDialog.CELL_CONTINUE, dialog.selected());
        assertTrue("无队列时保留音乐播放入口", dialog.musicAvailable());
        assertTrue(dialog.enterMusicBar());

        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        MusicQueue q = new MusicQueue();
        q.playQueue(Arrays.asList(a), 0);
        q.onPrepared();
        dialog.setMusic(q.snapshot());
        assertTrue(dialog.musicAvailable());
        assertTrue(dialog.enterMusicBar());
        assertEquals("默认焦点落在暂停/播放键", PauseDialog.MUSIC_BASE + MusicBar.ACTION_TOGGLE, dialog.selected());
        assertEquals(PauseDialog.RESULT_MUSIC_TOGGLE, dialog.activate());
        dialog.select(PauseDialog.MUSIC_BASE + MusicBar.ACTION_FAV);
        assertEquals(PauseDialog.RESULT_MUSIC_FAV, dialog.activate());
        dialog.leaveMusicBar();
        assertFalse(dialog.musicBarFocused());
        assertEquals("上移回游戏手柄", PauseDialog.CELL_PHONE_PAD, dialog.selected());
        assertTrue(dialog.enterMusicBar());
        dialog.select(PauseDialog.MUSIC_BASE + MusicBar.ACTION_STOP);
        assertEquals("v0.5.5.5 停止键", PauseDialog.RESULT_MUSIC_STOP, dialog.activate());
        assertEquals("停止键 = RESULT_MUSIC_PREV + ACTION_STOP",
                PauseDialog.RESULT_MUSIC_PREV + MusicBar.ACTION_STOP, PauseDialog.RESULT_MUSIC_STOP);
    }

    @Test public void pauseDialogFocusExtendsCountWhenMusicAvailable() {
        PauseDialog dialog = new PauseDialog();
        final int[] activated = {-1};
        PauseDialogFocus focus = new PauseDialogFocus(dialog, new PauseDialogFocus.Host() {
            @Override public void activateItem(int cell) { activated[0] = cell; }
            @Override public void dismiss() { }
            @Override public void changed() { }
        });
        dialog.open();
        assertEquals(PauseDialog.APP_BASE, focus.count());
        MusicQueue q = new MusicQueue();
        MusicTrack a = new MusicTrack("s", "A", "http://a.com/a.mp3", MusicTrack.DIRECT, "");
        q.playQueue(Arrays.asList(a), 0);
        q.onPrepared();
        dialog.setMusic(q.snapshot());
        assertEquals("宿主、音乐与动态应用入口", PauseDialog.APP_BASE, focus.count());
        dialog.select(6);
        assertTrue("九宫格底行下移进入音乐条", focus.move(0, 1));
        assertEquals(PauseDialog.MUSIC_BASE + MusicBar.ACTION_TOGGLE, focus.focus());
        assertTrue(focus.activate(focus.focus()));
        assertEquals(PauseDialog.MUSIC_BASE + MusicBar.ACTION_TOGGLE, activated[0]);
        assertTrue(focus.move(-1, 0));
        assertEquals("左移到收藏键", PauseDialog.MUSIC_BASE + MusicBar.ACTION_FAV, focus.focus());
        assertFalse("上一首置灰时跳过，焦点留在收藏键", focus.move(-1, 0));
        assertTrue("上移回九宫格", focus.move(0, -1));
        assertFalse(dialog.musicBarFocused());
    }

    /* ---------------- 四、音乐源规则与验证清单 ---------------- */

    @Test public void musicSourceRulesAllowHttpDirectLinksAndRejectMarketHttp() {
        assertFalse(SourceRules.validate("market", "A", "http://a.com/index.json",
                new ArrayList<String>(), new ArrayList<String>()).ok);
        SourceRules.Result r = SourceRules.validate("music", "Jazz", "http://listen.mrg.fm:8060/stream",
                new ArrayList<String>(), new ArrayList<String>());
        assertTrue(r.ok);
        assertEquals(SourceRules.OK_MUSIC, r.message);
        assertTrue(SourceRules.idFor("music", "http://a.com/a").startsWith("cmu-"));
        assertEquals(SourceRules.TYPE_MUSIC, SourceRules.normalizeType("music"));
    }

    @Test public void builtinMusicPresetIsShelvesIndexOnly() {
        List<MusicPresets.Bundle> bundles = MusicPresets.bundles();
        assertEquals("v0.5.5.5 内置只剩一条中文电台书架", 1, bundles.size());
        MusicPresets.Bundle shelves = bundles.get(0);
        assertEquals(MusicPresets.ID_SHELVES, shelves.id);
        assertEquals(MusicPresets.PRESET_SHELVES, shelves.uri);
        assertTrue("书架索引是真实 https 地址", MusicPresets.SHELVES_INDEX_URL.startsWith("https://"));
        assertTrue(MusicPresets.SHELVES_INDEX_URL.contains("Qign/wanban-apps/main/music/shelves/"));
        assertEquals("置位地址解析成书架索引", MusicPresets.SHELVES_INDEX_URL,
                MusicPresets.resolveUrl(MusicPresets.PRESET_SHELVES));
        assertEquals("普通源地址原样返回", "http://a.com/x.mp3", MusicPresets.resolveUrl("http://a.com/x.mp3"));
        assertTrue(shelves.name.length() <= SourceRules.NAME_MAX);
        assertFalse("中文名合法", shelves.name.trim().isEmpty());
    }

    @Test public void settingsScreenWiresUnlockedMusicTab() throws Exception {
        assertEquals("音乐源", SettingsPage.SRC_TAB_MUSIC);
        assertEquals(2, SettingsPage.SRC_ROW_TAB_MUSIC);
        assertEquals("已启用 · 点行选歌单", SettingsPage.musicSourceStatus(true));
        assertEquals("已停用", SettingsPage.musicSourceStatus(false));
        assertTrue(SettingsPage.sourceMeta("music", false, true, "cmu-1", false).contains("点行选歌单"));
        assertTrue(SettingsPage.sourceMeta("music", false, true, MusicPresets.ID_SHELVES, false).contains("歌单"));
        String screen = read("app/src/main/java/tv/wanban/core/settings/SettingsScreen.java");
        assertTrue("音乐源点行进入歌单（解析源→歌单→歌曲）", screen.contains("MusicHub.browseSource(context, e.url, e.id, e.name)"));
        assertTrue("音乐源页按设计提供停止播放", screen.contains("MusicHub.stop(context)"));
        assertTrue("删除当前音乐源清空歌单库与队列", screen.contains("MusicHub.removeSource(context,sourceDeleteEntry.id)"));
        assertTrue("添加源弹窗 3 个 tab 全启用", screen.contains("String[] tabLabels = {SettingsPage.SRC_TAB_MARKET, SettingsPage.SRC_TAB_LIVE, SettingsPage.SRC_TAB_MUSIC}"));
    }

    @Test public void manifestAndServiceWireForegroundPlayback() throws Exception {
        String manifest = read("app/src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE"));
        /* 组件类名必须是全限定名：application 的 package 是 tv.wanban.arcade，
         * 写成 .service.music.MusicService 会被拼成 tv.wanban.arcade.service.music.MusicService，
         * PMS 找不到组件（电视实测 startService → "not found from pms"）。 */
        assertTrue(manifest.contains("android:name=\"tv.wanban.service.music.MusicService\""));
        assertFalse(manifest.contains("android:name=\".service.music.MusicService\""));
        String service = read("app/src/main/java/tv/wanban/service/music/MusicService.java");
        assertTrue(service.contains("new MediaSession(") && service.contains("startForeground("));
        assertTrue("onStartCommand 先挂前台通知再同步，满足 startForegroundService 5 秒约束",
                service.contains("postForeground(snapshot)")
                        && service.indexOf("postForeground(snapshot)") < service.indexOf("notifyState();"));
        assertTrue(service.contains("onPlay() { MusicHub.play("));
        assertTrue(service.contains("onPause() { MusicHub.pause("));
        assertTrue("prepareAsync 有超时兜底", service.contains("PREPARE_TIMEOUT_MS"));
        assertTrue("超时直接关服务并提示错误", service.contains("MusicHub.failAndStop(MusicService.this, reason)"));
        String hub = read("app/src/main/java/tv/wanban/service/music/MusicHub.java");
        assertTrue("硬失败不重试：置 ERROR + stopPlayback", hub.contains("static void failAndStop(Context context, String reason)") && hub.contains("s.stopPlayback()"));
        assertTrue("服务迟到 attach 时补开当前曲目", hub.contains("static synchronized void attach(MusicService s)") && hub.contains("startCurrent(ctx)"));
        assertTrue("源解析留在可插拔 Provider 后", hub.contains("MusicProvider") || hub.contains("DirectUrlProvider"));
    }

    @Test public void musicSourceListDoesNotLeakMarketBuiltins() throws Exception {
        String store = read("app/src/main/java/tv/wanban/service/market/SourceStore.java");
        assertTrue("市场内置源只加给 TYPE_MARKET", store.contains("else if (SourceRules.TYPE_MARKET.equals(type))"));
        assertFalse("音乐源不再落进市场内置源分支", store.contains("} else {\n            for (MarketSources.Source s"));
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
