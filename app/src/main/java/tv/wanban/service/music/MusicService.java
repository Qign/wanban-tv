package tv.wanban.service.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;

import tv.wanban.arcade.MainActivity;

/**
 * 宿主音乐前台 Service + MediaPlayer 引擎 + MediaSession（仅播放期间存活）。
 *
 * <p>不引入 ExoPlayer / JS 引擎 / 任何第三方依赖；音频焦点丢失即暂停、恢复不自动续播。
 */
public final class MusicService extends Service {
    private static final String TAG = "WanbanMusic";
    private static final String CHANNEL_ID = "wanban_music";
    private static final int NOTIFICATION_ID = 20261229;

    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audioManager;
    private float volume = 1f;
    private boolean focusHeld;
    /** 每次 open 递增，用来让过期的 prepare/超时回调失效。 */
    private int openSeq;
    private boolean prepared;
    /** stopPlayback 已调用、等待系统销毁；期间再次被拉起（停止后立刻播放）会被 onStartCommand 复位。 */
    private boolean stopping;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final long PREPARE_TIMEOUT_MS = 15000L;

    private final AudioManager.OnAudioFocusChangeListener focusListener = new AudioManager.OnAudioFocusChangeListener() {
        @Override public void onAudioFocusChange(int change) {
            if (change == AudioManager.AUDIOFOCUS_LOSS
                    || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                    || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                if (focusHeld) MusicHub.onAudioFocusLost(MusicService.this);
            }
        }
    };

    private final MediaSession.Callback sessionCallback = new MediaSession.Callback() {
        @Override public void onPlay() { MusicHub.play(MusicService.this); }
        @Override public void onPause() { MusicHub.pause(MusicService.this); }
        @Override public void onSkipToNext() { MusicHub.next(MusicService.this); }
        @Override public void onSkipToPrevious() { MusicHub.prev(MusicService.this); }
        @Override public void onStop() { MusicHub.stop(MusicService.this); }
    };

    @Override public void onCreate() {
        super.onCreate();
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        initChannel();
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        session = new MediaSession(this, "WanbanMusic");
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(sessionCallback);
        session.setSessionActivity(pi);
        session.setActive(true);
        MusicHub.attach(this);
    }

    private void initChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "背景音乐", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("玩伴 TV 音乐播放");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        /* 停止后立刻再播放：系统可能把新的 start 投给尚未销毁的旧实例，这里复位停止标记并重新挂上。 */
        boolean restarting = stopping;
        stopping = false;
        if (restarting && session != null) session.setActive(true);
        MusicHub.attach(this);
        /* startForegroundService 要求 5 秒内 startForeground，先无条件挂上前台通知，再同步状态。 */
        MusicQueue.MusicSnapshot snapshot = MusicHub.snapshot(this);
        postForeground(snapshot);
        if (snapshot.state == MusicQueue.State.STOPPED || snapshot.state == MusicQueue.State.IDLE) {
            stopPlayback();
            return START_NOT_STICKY;
        }
        if (restarting && snapshot.state == MusicQueue.State.RESOLVING) MusicHub.startCurrent(this);
        notifyState();
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        releasePlayer();
        abandonFocus();
        if (session != null) {
            try { session.setActive(false); session.release(); } catch (Exception ignored) { }
            session = null;
        }
        MusicHub.detach(this);
        super.onDestroy();
    }

    /** 打开一条已解析的播放源并异步准备（主线程）。 */
    void open(MusicTrack.PlaybackSource source) {
        releasePlayer();
        if (source == null || source.url.isEmpty()) {
            MusicHub.onError(this, "播放地址为空");
            return;
        }
        try {
            if (!focusHeld && audioManager != null) {
                focusHeld = audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
        } catch (RuntimeException failure) {
            Log.w(TAG, "audio focus denied", failure);
        }
        if (!focusHeld) {
            MusicHub.onAudioFocusLost(this);
            return;
        }
        try {
            final int seq = ++openSeq;
            prepared = false;
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA).build());
            if (!source.headers.isEmpty()) {
                player.setDataSource(this, android.net.Uri.parse(source.url), parseHeaders(source.headers));
            } else {
                player.setDataSource(source.url);
            }
            player.setVolume(volume, volume);
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer mp) {
                    if (seq != openSeq) return;
                    prepared = true;
                    MusicHub.onPrepared(MusicService.this);
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                    if (seq != openSeq) return true;
                    MusicHub.onError(MusicService.this, "音频解码或网络失败(" + what + ")");
                    return true;
                }
            });
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override public void onCompletion(MediaPlayer mp) {
                    if (seq != openSeq) return;
                    MusicHub.onCompletion(MusicService.this);
                }
            });
            MusicHub.queue(this).markBuffering();
            notifyState();
            player.prepareAsync();
            /* 直播流偶发连上不回数据：超时不再重试、不自动换台，直接停服务并提示错误。 */
            main.postDelayed(new Runnable() {
                @Override public void run() {
                    if (seq == openSeq && !prepared && player != null) {
                        String reason = "音频流响应超时，已停止播放";
                        MusicHub.failAndStop(MusicService.this, reason);
                        try {
                            android.widget.Toast.makeText(getApplicationContext(), reason,
                                    android.widget.Toast.LENGTH_LONG).show();
                        } catch (Exception ignored) { }
                    }
                }
            }, PREPARE_TIMEOUT_MS);
        } catch (Exception error) {
            Log.w(TAG, "open failed: " + error);
            MusicHub.onError(this, "无法打开音频流");
        }
    }

    private static Map<String, String> parseHeaders(String raw) {
        Map<String, String> out = new HashMap<String, String>();
        for (String line : raw.split("\\r?\\n")) {
            int colon = line.indexOf(':');
            if (colon > 0) out.put(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
        }
        return out;
    }

    void startPlayer() {
        try {
            if (focusHeld && prepared && player != null && !player.isPlaying()) player.start();
        } catch (Exception error) {
            Log.w(TAG, "start failed: " + error);
            MusicHub.onError(this, "播放启动失败");
        }
        notifyState();
    }

    private void abandonFocus() {
        if (!focusHeld) return;
        focusHeld = false;
        try { audioManager.abandonAudioFocus(focusListener); } catch (Exception ignored) { }
    }

    void pausePlayer() {
        // 继续播放本来就会重新解析当前流，直接作废准备回调和超时任务。
        releasePlayer();
        abandonFocus();
    }

    void setMusicVolume(float value) {
        volume = Math.max(0f, Math.min(1f, value));
        try { if (player != null) player.setVolume(volume, volume); } catch (Exception ignored) { }
    }

    void stopPlayback() {
        stopping = true;
        releasePlayer();
        abandonFocus();
        try { stopForeground(true); } catch (Exception ignored) { }
        if (session != null) session.setActive(false);
        stopSelf();
    }

    /** stopPlayback 已调用（实例待销毁）。 */
    boolean isStopping() { return stopping; }

    void releasePlayer() {
        openSeq++;
        prepared = false;
        if (player != null) {
            try { player.release(); } catch (Exception ignored) { }
            player = null;
        }
    }

    void updateSession() { notifyState(); }

    /** 通知栏与 MediaSession 状态同步（每帧 UI 只读 MusicHub 快照，不依赖此回调）。 */
    void notifyState() {
        MusicQueue.MusicSnapshot snap = MusicHub.snapshot(this);
        if (session != null) {
            int state = snap.playing() ? PlaybackState.STATE_PLAYING
                    : snap.busy() ? PlaybackState.STATE_BUFFERING
                    : snap.state == MusicQueue.State.PAUSED ? PlaybackState.STATE_PAUSED
                    : snap.state == MusicQueue.State.STOPPED ? PlaybackState.STATE_STOPPED
                    : snap.error() ? PlaybackState.STATE_ERROR : PlaybackState.STATE_NONE;
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                    | PlaybackState.ACTION_STOP;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .setActions(actions).build());
            session.setMetadata(new android.media.MediaMetadata.Builder()
                    .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, snap.title)
                    .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "玩伴 TV · 音乐源")
                    .build());
        }
        /* 只有播放中 / 载入中 / 暂停（服务仍存活）才挂前台通知；
         * 已停止 / 播完 / 出错后 stopPlayback 已撤通知并 stopSelf，不能在这里重新 startForeground。 */
        if (snap.state == MusicQueue.State.PLAYING || snap.state == MusicQueue.State.BUFFERING
                || snap.state == MusicQueue.State.RESOLVING || snap.state == MusicQueue.State.PAUSED) {
            postForeground(snap);
        }
    }

    private void postForeground(MusicQueue.MusicSnapshot snap) {
        try {
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
            b.setContentTitle(snap.title.isEmpty() ? "玩伴 TV · 音乐" : snap.title)
                    .setContentText(snap.statusLine())
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setOngoing(snap.playing())
                    .setOnlyAlertOnce(true);
            startForeground(NOTIFICATION_ID, b.build());
        } catch (Exception error) {
            Log.w(TAG, "foreground notification failed: " + error);
        }
    }
}
