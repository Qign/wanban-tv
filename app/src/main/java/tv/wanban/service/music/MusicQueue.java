package tv.wanban.service.music;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 宿主音乐状态机（评估稿 §5.2，纯 Java 无 Android 依赖）。
 *
 * <pre>
 * IDLE ─PLAY_QUEUE─▶ RESOLVING ─ok─▶ BUFFERING ─prepared─▶ PLAYING
 *                        │                │                   ├─ PAUSE ─▶ PAUSED ─ RESUME ─┐
 *                        │ fail           │ fail              └─ COMPLETED ─ 自动下一首 ───┘
 *                        ▼                ▼
 *                      ERROR ◀────────────┘
 * </pre>
 *
 * <p>不循环队列，到边界停住；连续 3 首解析/解码失败进入 ERROR 并提示，不无限重试。
 * 结束播放清空队列回到 IDLE；STOPPED 仅保留旧状态兼容。
 */
public final class MusicQueue {
    public enum State { IDLE, RESOLVING, BUFFERING, PLAYING, PAUSED, STOPPED, ERROR }

    public static final int MAX_QUEUE = 200;
    public static final int MAX_CONSECUTIVE_ERRORS = 3;

    private final List<MusicTrack> tracks = new ArrayList<MusicTrack>();
    private final Set<String> favorites = new HashSet<String>();
    private int index = -1;
    private State state = State.IDLE;
    private boolean musicOn = true;
    private int consecutiveErrors;
    private String message = "";

    public State state() { return state; }
    public int index() { return index; }
    public int size() { return tracks.size(); }
    public boolean musicOn() { return musicOn; }
    public String message() { return message; }
    public List<MusicTrack> tracks() { return new ArrayList<MusicTrack>(tracks); }
    public Set<String> favorites() { return new HashSet<String>(favorites); }

    public MusicTrack current() {
        return index >= 0 && index < tracks.size() ? tracks.get(index) : null;
    }

    /** 替换队列并指向 startIndex；越界归 0，空队列回 IDLE。 */
    public boolean playQueue(List<MusicTrack> list, int startIndex) {
        tracks.clear();
        if (list != null) {
            for (int i = 0; i < list.size() && i < MAX_QUEUE; i++) {
                if (list.get(i) != null && MusicParser.isPlayableUrl(list.get(i).url)) tracks.add(list.get(i));
            }
        }
        consecutiveErrors = 0;
        message = "";
        if (tracks.isEmpty()) {
            index = -1;
            state = State.IDLE;
            return false;
        }
        index = startIndex >= 0 && startIndex < tracks.size() ? startIndex : 0;
        state = musicOn ? State.RESOLVING : State.PAUSED;
        return true;
    }

    /** 重启恢复队列：填回元数据但停在暂停态，不自动联网播放。 */
    public void restorePaused(List<MusicTrack> list, int index) {
        playQueue(list, index);
        if (state == State.RESOLVING) state = musicOn ? State.PAUSED : State.IDLE;
    }

    public void markBuffering() {
        if (state == State.RESOLVING) state = State.BUFFERING;
    }

    /** 无队列且 music_on 时，由外部显式启动首首歌；切换队列不经此路径。 */
    public boolean startIfIdle(List<MusicTrack> list) {
        if (state != State.IDLE && state != State.ERROR) return false;
        return playQueue(list, 0);
    }

    public boolean toggle() {
        if (state == State.PLAYING || state == State.RESOLVING || state == State.BUFFERING) return pause();
        if (state == State.PAUSED || state == State.STOPPED || state == State.ERROR) return resume();
        return false;
    }

    public boolean pause() {
        if (state != State.PLAYING && state != State.BUFFERING && state != State.RESOLVING) return false;
        state = State.PAUSED;
        return true;
    }

    /** 暂停 / 已停止 / 出错后可重新解析当前曲目；队列与下标保持不变。 */
    public boolean resume() {
        if (state != State.PAUSED && state != State.STOPPED && state != State.ERROR) return false;
        if (!musicOn || current() == null) return false;
        state = State.RESOLVING;
        consecutiveErrors = 0;
        message = "";
        return true;
    }

    public boolean next() {
        return step(1);
    }

    public boolean prev() {
        return step(-1);
    }

    private boolean step(int delta) {
        if (tracks.isEmpty()) return false;
        int target = index + delta;
        if (target < 0 || target >= tracks.size()) return false;
        index = target;
        consecutiveErrors = 0;
        message = "";
        state = musicOn ? State.RESOLVING : State.PAUSED;
        return true;
    }

    /** MediaPlayer 就绪。 */
    public void onPrepared() {
        if (state != State.BUFFERING && state != State.RESOLVING) return;
        consecutiveErrors = 0;
        message = "";
        state = musicOn ? State.PLAYING : State.PAUSED;
    }

    /** 播放失败：连续 3 首失败进 ERROR；否则返回 true 表示应自动跳下一首。 */
    public boolean onError(String reason) {
        if (state != State.RESOLVING && state != State.BUFFERING && state != State.PLAYING) return false;
        consecutiveErrors++;
        message = reason == null || reason.isEmpty() ? "播放失败" : reason;
        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS || tracks.isEmpty()) {
            state = State.ERROR;
            return false;
        }
        if (index + 1 >= tracks.size()) {
            state = State.ERROR;
            return false;
        }
        index++;
        state = State.RESOLVING;
        return true;
    }

    /** 超时等硬失败：不跳下一首、不重试，直接停在 ERROR 并保留原因给 UI 提示。 */
    public void fail(String reason) {
        message = reason == null || reason.isEmpty() ? "播放失败" : reason;
        state = State.ERROR;
    }

    /** 单曲结束自动下一首；队尾停在 IDLE，不循环。 */
    public boolean onCompletion() {
        if (state != State.PLAYING) return false;
        if (index + 1 >= tracks.size()) {
            state = State.IDLE;
            return false;
        }
        index++;
        consecutiveErrors = 0;
        message = "";
        state = State.RESOLVING;
        return true;
    }

    public void onAudioFocusLost() {
        pause();
    }

    /** 独立音乐开关：关时暂停但不丢队列；开时保持暂停等用户继续。 */
    public void setMusicOn(boolean on) {
        musicOn = on;
        if (!on && (state == State.PLAYING || state == State.BUFFERING || state == State.RESOLVING)) {
            state = State.PAUSED;
        }
    }

    public boolean favoriteToggle() {
        MusicTrack t = current();
        if (t == null) return false;
        String key = t.key();
        if (favorites.contains(key)) { favorites.remove(key); return false; }
        favorites.add(key);
        return true;
    }

    public void setFavorites(Set<String> keys) {
        favorites.clear();
        if (keys != null) favorites.addAll(keys);
    }

    public boolean isFavorite() {
        MusicTrack t = current();
        return t != null && favorites.contains(t.key());
    }

    /**
     * 结束播放：清空队列、回到 IDLE，收藏保留。
     */
    public void stop() {
        clear();
    }

    /** 清空队列并回到 IDLE，保留收藏和音乐开关。 */
    public void clear() {
        tracks.clear();
        index = -1;
        consecutiveErrors = 0;
        message = "";
        state = State.IDLE;
    }

    /** 供 MusicBar 绘制的只读快照。 */
    public MusicSnapshot snapshot() {
        MusicTrack t = current();
        return new MusicSnapshot(state, t == null ? "" : t.displayTitle(), isFavorite(),
                musicOn, !tracks.isEmpty(), index > 0, index >= 0 && index + 1 < tracks.size(), message);
    }

    public static final class MusicSnapshot {
        public final State state;
        public final String title;
        public final boolean favorite;
        public final boolean musicOn;
        public final boolean hasQueue;
        public final boolean canPrev;
        public final boolean canNext;
        public final String message;
        /** 当前歌单标题（源 → 歌单 → 歌曲 的中间层，供面板与顶栏显示）。 */
        public final String playlistTitle;
        public final int playlistIndex;
        public final int playlistCount;
        /** 正在解析源 / 载入歌单曲目。 */
        public final boolean switching;

        public MusicSnapshot(State state, String title, boolean favorite, boolean musicOn,
                boolean hasQueue, boolean canPrev, boolean canNext, String message) {
            this(state, title, favorite, musicOn, hasQueue, canPrev, canNext, message, "", -1, 0, false);
        }

        public MusicSnapshot(State state, String title, boolean favorite, boolean musicOn,
                boolean hasQueue, boolean canPrev, boolean canNext, String message,
                String playlistTitle, int playlistIndex, int playlistCount, boolean switching) {
            this.state = state == null ? State.IDLE : state;
            this.title = title == null ? "" : title;
            this.favorite = favorite;
            this.musicOn = musicOn;
            this.hasQueue = hasQueue;
            this.canPrev = canPrev;
            this.canNext = canNext;
            this.message = message == null ? "" : message;
            this.playlistTitle = playlistTitle == null ? "" : playlistTitle;
            this.playlistIndex = playlistIndex;
            this.playlistCount = playlistCount;
            this.switching = switching;
        }

        /** 补上歌单层信息（由 MusicHub 组装，队列本身不感知歌单）。 */
        public MusicSnapshot withLibrary(String playlistTitle, int playlistIndex, int playlistCount, boolean switching) {
            return new MusicSnapshot(state, title, favorite, musicOn, hasQueue, canPrev, canNext, message,
                    playlistTitle, playlistIndex, playlistCount, switching);
        }

        public boolean playing() { return state == State.PLAYING; }
        public boolean stopped() { return state == State.STOPPED; }
        public boolean playable() { return musicOn && hasQueue; }
        public boolean busy() { return state == State.RESOLVING || state == State.BUFFERING; }
        public boolean error() { return state == State.ERROR; }

        public String rowStatus() {
            if (switching || state == State.RESOLVING) return "连接中";
            if (state == State.BUFFERING) return "缓冲中";
            if (state == State.ERROR) return "播放失败";
            if (state == State.PLAYING) return "播放中";
            if (state == State.PAUSED) return "已暂停";
            return "已停止";
        }

        public String statusLine() {
            if (!musicOn) return "背景音乐已关闭";
            if (switching) return "载入歌单中…";
            if (state == State.ERROR) return message.isEmpty() ? "播放失败" : message;
            if (!hasQueue) return "未播放 · 按播放开始";
            if (state == State.RESOLVING) return "加载中…";
            if (state == State.BUFFERING) return "缓冲中…";
            if (state == State.ERROR) return message.isEmpty() ? "播放失败" : message;
            if (state == State.STOPPED) return "已停止";
            if (state == State.PAUSED) return "已暂停";
            return "播放中";
        }
    }
}
