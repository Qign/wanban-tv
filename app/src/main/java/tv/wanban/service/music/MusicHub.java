package tv.wanban.service.music;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 宿主唯一音乐状态机入口（主线程事件驱动；后台线程只做源解析与换链）。
 *
 * <p>播放核心、宿主能力接口、状态数据永远留宿主；源解析放在 {@link MusicProvider} 后面。
 * 结构为「源 → 歌单 → 歌曲」：{@link #playSource} 解析出一个源下的歌单列表（{@link MusicLibrary}），
 * {@link #playPlaylist} 载入某个歌单的曲目进队列；队列始终只装当前歌单的曲目，
 * 上一首 / 下一首只在当前歌单内切换（大厅面板切歌单、暂停面板切歌单内曲目）。
 * 进程冷启动不初始化任何播放器或 Service，直到用户第一次点音乐源。
 */
public final class MusicHub {
    private static final String TAG = "WanbanMusic";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final DirectUrlProvider PROVIDER = new DirectUrlProvider();

    private static MusicQueue queue;
    private static MusicStore store;
    private static MusicService service;

    /** 当前源的歌单列表（主线程读写；Provider 结果统一 post 回主线程落地）。 */
    private static final List<MusicPlaylist> playlists = new ArrayList<MusicPlaylist>();
    private static int playlistIndex = -1;
    private static String librarySourceId = "";
    private static String librarySourceName = "";
    /** 正在解析源或载入歌单曲目。 */
    private static boolean playlistLoading;
    /** 解析代次：切源 / 切歌单后丢弃过期回调。 */
    private static int openSeq;
    private static int trackSeq;
    private static java.lang.ref.WeakReference<android.view.View> target = new java.lang.ref.WeakReference<>(null);

    public static void setTarget(android.view.View view) {
        target = new java.lang.ref.WeakReference<>(view);
    }

    private static void cancelPending() {
        openSeq++;
        trackSeq++;
        playlistLoading = false;
    }

    private MusicHub() { }

    public static synchronized MusicQueue queue(Context context) {
        if (queue == null && context != null) {
            queue = new MusicQueue();
            MusicStore s = store(context);
            if (s != null) {
                MusicStore.QueueState saved = s.restoreQueue();
                queue.setMusicOn(saved.musicOn);
                queue.setFavorites(s.favorites());
                /* 重启恢复队列但停在暂停态：只填元数据，不自动拉网络播放。 */
                queue.restorePaused(saved.tracks, saved.index);
                MusicStore.LibraryState lib = s.restoreLibrary();
                playlists.clear();
                playlists.addAll(lib.playlists);
                playlistIndex = lib.index;
                librarySourceId = lib.sourceId;
                librarySourceName = lib.sourceName;
            }
        }
        return queue;
    }

    private static synchronized MusicStore store(Context context) {
        if (store == null && context != null) store = MusicStore.get(context);
        return store;
    }

    static synchronized void attach(MusicService s) {
        boolean replaced = service != s;
        service = s;
        /* 服务 onCreate / 停止后重新拉起在新线程排队，可能晚于 startCurrent 的解析回调：
         * 那时 open 拿不到 service 实例会被跳过。这里补一次：队列仍停在 RESOLVING 就重新打开当前曲目。 */
        final MusicQueue q = queue;
        if (replaced && q != null && q.state() == MusicQueue.State.RESOLVING) {
            final Context ctx = s.getApplicationContext();
            MAIN.post(new Runnable() {
                @Override public void run() { if (service() == s && !s.isStopping()) startCurrent(ctx); }
            });
        }
    }

    static synchronized void detach(MusicService s) {
        if (service == s) service = null;
    }

    static synchronized MusicService service() { return service; }

    public static MusicQueue.MusicSnapshot snapshot(Context context) {
        MusicQueue q = queue(context);
        MusicQueue.MusicSnapshot snap = q == null
                ? new MusicQueue.MusicSnapshot(MusicQueue.State.IDLE, "", false, true, false, false, false, "")
                : q.snapshot();
        String title = playlistIndex >= 0 && playlistIndex < playlists.size()
                ? playlists.get(playlistIndex).title : "";
        return snap.withLibrary(title, playlistIndex, playlists.size(), playlistLoading);
    }

    /** 当前源歌单库快照：大厅音乐面板据此列歌单、切歌单。 */
    public static MusicLibrary libraryState() {
        return new MusicLibrary(playlists, playlistIndex, playlistLoading, librarySourceId, librarySourceName);
    }

    private static void persist(Context context) {
        MusicStore s = store(context);
        MusicQueue q = queue(context);
        if (s != null && q != null) {
            s.saveQueue(q.tracks(), q.index(), q.musicOn());
            s.saveFavorites(q.favorites());
            s.saveLibrary(playlists, playlistIndex, librarySourceId, librarySourceName);
        }
    }

    private static void ensureService(Context context) {
        if (context == null) return;
        if (service != null && !service.isStopping()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(new android.content.Intent(context, MusicService.class));
            else context.startService(new android.content.Intent(context, MusicService.class));
        } catch (Exception error) {
            Log.w(TAG, "start foreground service failed: " + error);
            try { context.startService(new android.content.Intent(context, MusicService.class)); } catch (Exception ignored) { }
        }
    }

    /** 释放播放服务但保留 Hub 的 service 引用：停止后立刻再播由 ensureService / attach 接力。 */
    private static void stopService() {
        MusicService s = service();
        if (s != null) s.stopPlayback();
    }

    /**
     * 打开音乐源：后台解析源 → 歌单列表，落到主线程后自动载入第 1 个歌单开始播放。
     * （内置书架 1 源 10 歌单；用户 RSS / m3u / 直链 1 源 1 歌单。）
     */
    public static void playSource(final Context context, final String url, final String sourceId, final String name) {
        if (context == null || url == null || url.trim().isEmpty()) return;
        final int seq = ++openSeq;
        playlistLoading = true;
        notifyChanged();
        IO.execute(new Runnable() {
            @Override public void run() {
                final List<MusicPlaylist> list = PROVIDER.playlists(url, sourceId, name);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (seq != openSeq) return;
                        if (list == null || list.isEmpty()) {
                            playlistLoading = false;
                            Log.w(TAG, "no playlist from " + url);
                            notifyChanged();
                            return;
                        }
                        playlists.clear();
                        playlists.addAll(list);
                        playlistIndex = -1;
                        librarySourceId = sourceId == null ? "" : sourceId;
                        librarySourceName = name == null ? "" : name;
                        playlistLoading = false;
                        persist(context);
                        loadPlaylist(context, 0);
                    }
                });
            }
        });
    }

    /** 切换并播放指定歌单（大厅音乐面板选择歌单）。 */
    public static void playPlaylist(Context context, int index) {
        if (context == null) return;
        if (index < 0 || index >= playlists.size()) return;
        loadPlaylist(context, index);
    }

    private static void loadPlaylist(final Context context, final int index) {
        if (index < 0 || index >= playlists.size()) return;
        final MusicPlaylist playlist = playlists.get(index);
        final MusicQueue q = queue(context);
        boolean same = index == playlistIndex && q != null && q.size() > 0;
        if (same) {
            if (playlistLoading) {
                cancelPending();
                notifyChanged();
            }
            /* 点的就是当前歌单：已停止 / 暂停 / 出错时相当于继续播放，正在播就不重载。 */
            MusicQueue.State st = q.state();
            if (st == MusicQueue.State.STOPPED || st == MusicQueue.State.PAUSED || st == MusicQueue.State.ERROR) {
                toggle(context);
            }
            return;
        }
        final int seq = ++openSeq;
        playlistLoading = true;
        notifyChanged();
        IO.execute(new Runnable() {
            @Override public void run() {
                final List<MusicTrack> tracks = PROVIDER.tracks(playlist, librarySourceName);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (seq != openSeq) return;
                        playlistLoading = false;
                        if (tracks == null || tracks.isEmpty()) {
                            Log.w(TAG, "no playable track from " + playlist.url);
                            notifyChanged();
                            return;
                        }
                        playlistIndex = index;
                        playTracks(context, tracks, 0);
                    }
                });
            }
        });
    }

    public static void playTracks(Context context, List<MusicTrack> tracks, int index) {
        MusicQueue q = queue(context);
        if (q == null || !q.playQueue(tracks, index)) return;
        if (!q.musicOn()) {
            persist(context);
            notifyChanged();
            return;
        }
        ensureService(context);
        persist(context);
        startCurrent(context);
    }

    static void startCurrent(final Context context) {
        final MusicQueue q = queue(context);
        if (q == null) return;
        final MusicTrack track = q.current();
        if (track == null || q.state() != MusicQueue.State.RESOLVING) return;
        final int seq = ++trackSeq;
        MusicService active = service();
        if (active != null) active.releasePlayer();
        notifyChanged();
        IO.execute(new Runnable() {
            @Override public void run() {
                final MusicTrack.PlaybackSource ps = PROVIDER.resolve(track);
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        MusicQueue cur = queue(context);
                        if (seq != trackSeq || cur == null || cur.state() != MusicQueue.State.RESOLVING
                                || cur.current() != track) return;
                        MusicService s = service();
                        if (s != null && !s.isStopping()) s.open(ps);
                    }
                });
            }
        });
    }

    public static void toggle(Context context) {
        MusicQueue q = queue(context);
        if (q == null) return;
        MusicQueue.State state = q.state();
        if (state == MusicQueue.State.PLAYING || state == MusicQueue.State.RESOLVING
                || state == MusicQueue.State.BUFFERING || playlistLoading) pause(context);
        else play(context);
    }

    public static void play(Context context) {
        MusicQueue q = queue(context);
        if (q == null || playlistLoading || !q.resume()) return;
        ensureService(context);
        persist(context);
        startCurrent(context);
    }

    public static void pause(Context context) {
        MusicQueue q = queue(context);
        boolean loading = playlistLoading;
        cancelPending();
        if (q == null || (!q.pause() && !loading)) return;
        MusicService s = service();
        if (s != null) s.pausePlayer();
        persist(context);
        notifyChanged();
    }

    public static void next(Context context) {
        MusicQueue q = queue(context);
        if (q == null || !q.musicOn() || !q.next()) return;
        cancelPending();
        ensureService(context);
        persist(context);
        startCurrent(context);
    }

    public static void prev(Context context) {
        MusicQueue q = queue(context);
        if (q == null || !q.musicOn() || !q.prev()) return;
        cancelPending();
        ensureService(context);
        persist(context);
        startCurrent(context);
    }

    public static void favoriteToggle(Context context) {
        MusicQueue q = queue(context);
        if (q == null || !q.favoriteToggle()) return;
        persist(context);
        notifyChanged();
    }

    /**
     * 停止播放：释放播放服务、撤掉前台通知，但保留队列、当前歌单与曲目位置。
     * 主页顶栏音乐条仍在（显示「已停止」），再按播放从当前曲目重新开始。
     */
    public static void stop(Context context) {
        cancelPending();
        MusicQueue q = queue(context);
        if (q != null) q.stop();
        stopService();
        persist(context);
        notifyChanged();
    }

    /** 清空播放队列与歌单库（移除当前音乐源或重置时用）。 */
    public static void clear(Context context) {
        MusicQueue q = queue(context);
        if (q != null) q.clear();
        cancelPending();
        playlists.clear();
        playlistIndex = -1;
        librarySourceId = "";
        librarySourceName = "";
        stopService();
        persist(context);
        notifyChanged();
    }

    /** 移除某个音乐源时调用：若正是当前歌单库所属源则清空，否则不动正在播放的内容。 */
    public static void removeSource(Context context, String sourceId) {
        if (sourceId != null && sourceId.equals(librarySourceId)) clear(context);
    }

    public static void setMusicOn(Context context, boolean on) {
        MusicQueue q = queue(context);
        if (q == null) return;
        q.setMusicOn(on);
        if (!on) {
            cancelPending();
            MusicService s = service();
            if (s != null) s.pausePlayer();
        }
        persist(context);
        notifyChanged();
    }

    public static void setVolume(Context context, float volume) {
        MusicService s = service();
        if (s != null) s.setMusicVolume(volume);
    }

    /* ---------------- MediaPlayer 事件回调（主线程） ---------------- */

    static void onPrepared(Context context) {
        MusicQueue q = queue(context);
        if (q == null) return;
        q.onPrepared();
        MusicService s = service();
        if (s != null) {
            if (q.state() == MusicQueue.State.PLAYING) s.startPlayer();
            s.updateSession();
        }
        persist(context);
        notifyChanged();
    }

    static void onError(Context context, String reason) {
        MusicQueue q = queue(context);
        if (q == null) return;
        boolean skip = q.onError(reason);
        persist(context);
        MusicService s = service();
        if (s != null) s.updateSession();
        if (skip) startCurrent(context);
        else { if (s != null) s.stopPlayback(); notifyChanged(); }
    }

    static void onCompletion(Context context) {
        MusicQueue q = queue(context);
        if (q == null) return;
        boolean advance = q.onCompletion();
        persist(context);
        if (advance) startCurrent(context);
        else {
            MusicService s = service();
            if (s != null) s.stopPlayback();
            notifyChanged();
        }
    }

    /** 超时等硬失败：不重试、不换台，置 ERROR 并直接关闭播放服务，由 UI 显示原因。 */
    static void failAndStop(Context context, String reason) {
        MusicQueue q = queue(context);
        if (q != null) q.fail(reason);
        stopService();
        notifyChanged();
        persist(context);
    }

    static void onAudioFocusLost(Context context) {
        MusicQueue q = queue(context);
        if (q == null) return;
        cancelPending();
        q.onAudioFocusLost();
        MusicService s = service();
        if (s != null) { s.pausePlayer(); s.updateSession(); }
        persist(context);
        notifyChanged();
    }

    private static void notifyChanged() {
        android.view.View view = target.get();
        if (view != null) view.postInvalidate();
        MusicService s = service();
        if (s != null && !s.isStopping()) s.notifyState();
    }
}
