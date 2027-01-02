package tv.wanban.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.live.LiveProbeConfig;
import tv.wanban.service.nes.NesLog;

/**
 * 直播播放页（v0.5.3.4：直播源改为 m3u 节目单 + OK 弹出节目单手动选台）。
 *
 * <p>只从分发仓库 {@code wanban-apps/live-probe.json}（v2）取节目单地址（内置兜底），本地解析后按分组展示；
 * http(s) 的 .m3u8/.mp4 走系统 {@link VideoView}，{@code webview://} 网页源按需创建系统 {@link WebView} 承载。
 * 宿主代码与资源不包含任何播放流地址或网页频道地址。
 * 列表关闭时 ↑↓/←→ 换台、OK 打开节目单、Back 返回大厅；节目单为左分组 / 右频道双栏：
 * 左栏 ↑↓ 切分组、OK 或 → 进入右栏，右栏 ↑↓ 选频道、OK 确认换台、← 回左栏，Back 关闭；
 * 底部状态 / 操作说明首次进入显示 5 秒后自动隐藏（失败提示保留到下次操作）；
 * 右上角常驻黑色半透底时间，打开节目单时让位隐藏。
 */
public final class LiveProbeActivity extends Activity {
    private static final String TAG = "WanbanLiveProbe";
    private static final String UA = "WanbanTV/" + BuildConfig.VERSION_NAME;
    private static final long MAX_MANIFEST_BYTES = 256L * 1024L;
    private static final long MAX_M3U_BYTES = 2L * 1024L * 1024L;
    private static final long STATUS_HIDE_MS = 5000L;
    private static final String CACHE_DIR = "live";
    private static final String CACHE_FILE = "iptv.m3u";
    private static final String PREFS = "live";
    private static final String PREF_LAST_ID = "last_channel_id";

    private FrameLayout root;
    private VideoView video;
    private WebView web;
    private boolean webMode;
    private TextView status;
    private TextView clock;
    private TextView back;
    private ChannelListPanel panel;
    private SharedPreferences prefs;
    private tv.wanban.service.live.LiveHistory history;
    private String loadingChannelId="";
    private final Runnable loadSelected = () -> playCurrent("换台");

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final List<LiveProbeConfig.Channel> channels = new ArrayList<LiveProbeConfig.Channel>();
    private final LiveListNav nav = new LiveListNav();
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private int index = 0;
    private boolean listOpen = false;
    private boolean loading = false;
    private boolean playbackFailed;
    private String playbackStatus = "载入中…";
    private final Runnable playbackTimeout = () -> {
        playbackFailed = true;
        playbackStatus = "连接超时 · OK 重试 · ↑↓ 换台";
        setStatus(statusLine(playbackStatus), true);
    };
    private AudioManager audio;
    private boolean audioFocused;
    private String musicBeforeLive="";

    /** 底部状态条自动隐藏：每次显示后 5 秒收起，不再常驻遮挡画面。 */
    private final Runnable hideStatus = new Runnable() {
        @Override
        public void run() {
            if (status != null && !listOpen) {
                status.setVisibility(View.INVISIBLE);
                if (back != null) back.setVisibility(View.INVISIBLE);
            }
        }
    };

    /** 右上角时钟：整分钟刷新，避免每秒唤醒绘制。 */
    private final Runnable tickClock = new Runnable() {
        @Override
        public void run() {
            if (clock == null) return;
            clock.setText(clockFormat.format(new Date()));
            long now = System.currentTimeMillis();
            main.postDelayed(this, 60000L - (now % 60000L) + 50L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        NesLog.init(this);
        musicBeforeLive=tv.wanban.service.music.MusicHub.suspendForLive(this);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        history = new tv.wanban.service.live.LiveHistory(prefs.getString("recent_channels","[]"));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        root = new FrameLayout(this);
        root.setBackgroundColor(UiTokens.Colors.BG_BASE);
        video = new VideoView(this);
        // Remote navigation belongs to this activity, including while VideoView has focus.
        video.setFocusable(false);
        video.setFocusableInTouchMode(false);
        root.addView(video, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        /* 右上角时间：黑色半透药丸底 + 白色时间（text/primary），安全边距内 28/48dp。 */
        clock = new TextView(this);
        clock.setTextColor(UiTokens.Colors.TEXT_PRIMARY);
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f);
        clock.setTypeface(UiTokens.typefaceForWeight(600));
        GradientDrawable clockBg = new GradientDrawable();
        clockBg.setColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 55f));
        clockBg.setCornerRadius(dp(12));
        clock.setBackground(clockBg);
        clock.setPadding(dp(14), dp(6), dp(14), dp(6));
        FrameLayout.LayoutParams clockParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        clockParams.topMargin = dp(28);
        clockParams.rightMargin = dp(48);
        root.addView(clock, clockParams);

        status = new TextView(this);
        status.setTextColor(UiTokens.Colors.TEXT_PRIMARY);
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f);
        status.setBackgroundColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 70f));
        int pad = dp(20);
        status.setPadding(pad, dp(12), pad, dp(12));
        status.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(status, statusParams);

        panel = new ChannelListPanel();
        panel.setVisibility(View.GONE);
        root.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        back=new TextView(this);
        back.setText("‹ 返回");back.setTextColor(UiTokens.Colors.TEXT_PRIMARY);back.setTextSize(16);
        back.setGravity(Gravity.CENTER);back.setBackgroundColor(0xaa202a36);
        FrameLayout.LayoutParams backLayout=new FrameLayout.LayoutParams(dp(88),dp(48),Gravity.TOP|Gravity.START);
        backLayout.leftMargin=dp(16);backLayout.topMargin=dp(12);root.addView(back,backLayout);
        back.setOnClickListener(v -> {if(listOpen)closeList();else finish();});
        back.setFocusable(false);
        video.setOnClickListener(v -> {if(playbackFailed)playCurrent("重试");else openList();});
        status.setOnClickListener(v -> {if(playbackFailed)playCurrent("重试");else openList();});
        setContentView(root);

        video.setOnPreparedListener(mp -> {
            if (!selectedIsLoading()) return;
            main.removeCallbacks(playbackTimeout);
            playbackFailed = false;
            playbackStatus = "播放中";
            mp.setVolume(1f, 1f);
            // 不能再调 playCurrent/setVideoPath：VideoView 内部在 onPrepared 回调返回后
            // 会接着调 mMediaPlayer.getVideoWidth()，重建播放器会让该调用抛 IllegalStateException。
            if (!listOpen && !webMode) setStatus(statusLine("播放中"));
        });
        video.setOnErrorListener((mp, what, extra) -> {
            if (webMode || !selectedIsLoading()) return true;
            main.removeCallbacks(playbackTimeout);
            playbackFailed=true;
            playbackStatus = "播放失败 · OK 重试 · ↑↓ 换台";
            if (!listOpen) setStatus(statusLine(playbackStatus), true);
            Log.w(TAG, "VideoView error what=" + what + " extra=" + extra + " url=" + currentUrl());
            return true;
        });
        video.setOnInfoListener((mp, what, extra) -> {
            if (webMode || !selectedIsLoading()) return false;
            if (what == android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rememberSuccessfulChannel();
            if (listOpen) return false;
            if (what == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START) setStatus(statusLine("缓冲中…"));
            else if (what == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END) setStatus(statusLine("播放中"));
            return false;
        });

        setStatus("正在拉取直播源…");
        loadSource();
    }

    @Override
    protected void onResume() {
        super.onResume();
        main.removeCallbacks(tickClock);
        tickClock.run();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(tickClock);
        main.removeCallbacks(loadSelected);
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Child views can consume DPAD_CENTER as play/pause before Activity.onKeyDown.
        // Route the complete remote key gesture before dispatching to the player.
        if (isNavigationKey(event.getKeyCode())) {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (event.getRepeatCount() == 0 || isDirectionKey(event.getKeyCode())))
                onKeyDown(event.getKeyCode(), event);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    static boolean isDirectionKey(int key) {
        return key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    static boolean isNavigationKey(int key) {
        return isDirectionKey(key) || key == KeyEvent.KEYCODE_BACK
                || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_SPACE || key == KeyEvent.KEYCODE_BUTTON_A;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                if (listOpen) {
                    closeList();
                } else {
                    finish();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (listOpen) {
                    nav.up();
                    panel.invalidate();
                } else {
                    step(-1);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (listOpen) {
                    nav.down();
                    panel.invalidate();
                } else {
                    step(1);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (listOpen) {
                    nav.left();
                    panel.invalidate();
                } else {
                    step(-1);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (listOpen) {
                    nav.right();
                    panel.invalidate();
                } else {
                    step(1);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (listOpen) confirmPick();
                else if(playbackFailed)playCurrent("重试");
                else openList();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(loadSelected);
        main.removeCallbacks(playbackTimeout);
        main.removeCallbacks(hideStatus);
        main.removeCallbacks(tickClock);
        pool.shutdownNow();
        if (video != null) video.stopPlayback();
        if (web != null) {
            web.stopLoading();
            web.destroy();
            web = null;
        }
        releaseAudioFocus();
        if(isFinishing())tv.wanban.service.music.MusicHub.resumeAfterLive(this,musicBeforeLive);
        super.onDestroy();
    }

    /* ===================== 节目单交互 ===================== */

    private void openList() {
        if (channels.isEmpty()) {
            if (!loading) loadSource();
            return;
        }
        listOpen = true;
        nav.open(index);
        main.removeCallbacks(hideStatus);
        status.setVisibility(View.INVISIBLE);
        back.setVisibility(View.INVISIBLE);
        clock.setVisibility(View.GONE);
        panel.setVisibility(View.VISIBLE);
        panel.invalidate();
    }

    private void closeList() {
        listOpen = false;
        panel.setVisibility(View.GONE);
        clock.setVisibility(View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        setStatus(statusLine(playbackStatus), playbackFailed);
    }

    /**
     * 确认键：左栏只把焦点切到右栏；右栏确认换台并关闭节目单。
     * 双栏焦点流转全部走 {@link LiveListNav}（左栏 ↑↓ 分组、OK/→ 进右栏；右栏 ↑↓ 频道、← 回左栏）。
     */
    private void confirmPick() {
        int picked = nav.confirm();
        if (picked < 0) {
            panel.invalidate();
            return;
        }
        if (picked >= channels.size()) return;
        index = picked;
        closeList();
        playCurrent("选台");
    }

    /* ===================== 播放与换台 ===================== */

    private void step(int delta) {
        if (channels.isEmpty()) return;
        index = (index + delta + channels.size()) % channels.size();
        main.removeCallbacks(playbackTimeout);
        main.removeCallbacks(loadSelected);
        playbackStatus = "准备换台…";
        playbackFailed = false;
        setStatus(statusLine(playbackStatus));
        main.postDelayed(loadSelected,250L);
    }

    private boolean selectedIsLoading() {
        return index>=0&&index<channels.size()&&channels.get(index).id.equals(loadingChannelId);
    }

    private void rememberSuccessfulChannel() {
        if (!selectedIsLoading() || prefs==null) return;
        history.played(loadingChannelId);
        prefs.edit().putString(PREF_LAST_ID,loadingChannelId).putString("recent_channels",history.json()).apply();
        rebuildGroups();
    }

    private String currentUrl() {
        return index >= 0 && index < channels.size() ? channels.get(index).url : "";
    }

    private String currentGroupName() {
        if (index < 0 || index >= channels.size()) return "";
        return channels.get(index).group;
    }

    private String statusLine(String verb) {
        if (channels.isEmpty()) return verb;
        LiveProbeConfig.Channel ch = channels.get(Math.max(0, Math.min(index, channels.size() - 1)));
        return "[" + ch.group + "] " + ch.name + " · " + verb + " · OK 节目单 · ↑↓ 换台 · Back 返回大厅";
    }

    private void playCurrent(String verb) {
        if (channels.isEmpty()) return;
        main.removeCallbacks(loadSelected);
        main.removeCallbacks(playbackTimeout);
        requestAudio();playbackFailed=false;
        playbackStatus = "载入中…";
        LiveProbeConfig.Channel ch = channels.get(index);
        loadingChannelId = ch.id;
        setStatus(statusLine(verb + " · " + playbackStatus));
        if (ch.web) {
            playWeb(ch.url);
            return;
        }
        showVideo();
        try {
            video.stopPlayback();
            video.setVideoPath(ch.url);
            video.start();
            main.postDelayed(playbackTimeout, 20000L);
        } catch (Throwable error) {
            playbackFailed=true;
            playbackStatus = "播放启动失败 · OK 重试";
            Log.w(TAG, "play failed url=" + ch.url + ": " + error);
            setStatus("播放启动失败：" + error.getMessage() + " · OK 重试 · Back 返回大厅", true);
        }
    }

    /** 网页频道：按需创建系统 WebView（选到该类频道才初始化，不预热），插在视频层之上、状态/节目单之下。 */
    private void playWeb(String url) {
        webMode = true;
        if (web == null) {
            WebView view = new WebView(this);
            WebSettings settings = view.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setMediaPlaybackRequiresUserGesture(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            settings.setLoadWithOverviewMode(true);
            settings.setUseWideViewPort(true);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            view.setWebViewClient(new WebViewClient() {
                @Override
                @SuppressWarnings("deprecation")
                public boolean shouldOverrideUrlLoading(WebView v, String target) {
                    return blockNonHttpNavigation(target);
                }

                @Override
                @SuppressWarnings("deprecation")
                public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
                    playbackFailed = true;
                    playbackStatus = "网页加载失败 · OK 重试";
                    setStatus(statusLine(playbackStatus), true);
                    Log.w(TAG, "Webview load error url=" + failingUrl + " code=" + code);
                }
            });
            root.addView(view, 1, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            web = view;
        }
        video.stopPlayback();
        video.setVisibility(View.INVISIBLE);
        web.setVisibility(View.VISIBLE);
        try {
            web.loadUrl(url);
        } catch (Throwable error) {
            Log.w(TAG, "web load failed url=" + url + ": " + error);
            setStatus("网页加载失败 · OK 重试 · ↑↓ 换台", true);
        }
    }

    /** 切回流频道时隐藏 WebView，避免其继续占用音频/画面。 */
    private void showVideo() {
        if (webMode) {
            webMode = false;
            if (web != null) {
                web.stopLoading();
                web.setVisibility(View.GONE);
            }
        }
        video.setVisibility(View.VISIBLE);
    }

    /** 仅放行 http(s) 站内跳转，拦截 intent:/tel:/自定义 scheme，防网页拉起外部应用。 */
    private static boolean blockNonHttpNavigation(String target) {
        if (target == null) return true;
        String lower = target.toLowerCase(Locale.US);
        return !lower.startsWith("https://") && !lower.startsWith("http://");
    }

    private void setStatus(String text) {
        setStatus(text, false);
    }

    /**
     * 更新底部状态条；sticky=false 时显示 5 秒后自动隐藏（首次进入的操作说明即走此路径），
     * sticky=true 用于播放 / 拉源失败等必须让用户看到的错误提示。
     */
    private void setStatus(String text, boolean sticky) {
        final String value = text;
        final boolean pin = sticky;
        main.post(() -> {
            if (status == null) return;
            status.setText(value);
            status.setVisibility(listOpen ? View.INVISIBLE : View.VISIBLE);
            if (back != null) back.setVisibility(listOpen ? View.INVISIBLE : View.VISIBLE);
            main.removeCallbacks(hideStatus);
            if (!pin && !listOpen) main.postDelayed(hideStatus, STATUS_HIDE_MS);
        });
    }

    private void requestAudio() {
        if (audio == null || audioFocused) return;
        audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        audioFocused = true;
    }

    private void releaseAudioFocus() {
        if (audio != null && audioFocused) {
            audio.abandonAudioFocus(null);
            audioFocused = false;
        }
    }

    /* ===================== 直播源加载 ===================== */

    private void loadSource() {
        if (loading) return;
        loading = true;
        setStatus("正在拉取直播源…");
        pool.execute(() -> {
            File cache = new File(new File(getFilesDir(), CACHE_DIR), CACHE_FILE);
            String cached = readText(cache);
            if (cached != null && LiveProbeConfig.looksLikePlaylist(cached)) {
                List<LiveProbeConfig.Channel> parsed = LiveProbeConfig.parseM3u(cached, new ArrayList<String>());
                if (!parsed.isEmpty()) runOnUiThread(() -> applyChannels(parsed, true));
            }
            String source = resolveSource();
            if (source == null || source.isEmpty()) {
                loading = false;
                runOnUiThread(() -> {
                    if (channels.isEmpty()) setStatus("未启用直播源 · 请在设置 › 源管理开启", true);
                });
                return;
            }
            String text = fetchSourceText(source);
            if (text == null) {
                loading = false;
                runOnUiThread(() -> {
                    if (channels.isEmpty()) setStatus("直播源拉取失败 · OK 重试 · Back 返回大厅", true);
                });
                return;
            }
            List<LiveProbeConfig.Channel> parsed = LiveProbeConfig.channelsForSource(source,text,new ArrayList<String>());
            if (parsed.isEmpty()) {
                loading = false;
                runOnUiThread(() -> {
                    if (channels.isEmpty()) setStatus("直播源无可用频道 · OK 重试 · Back 返回大厅", true);
                });
                return;
            }
            if (!text.equals(cached)) writeText(cache, text);
            loading = false;
            runOnUiThread(() -> applyChannels(parsed, false));
        });
    }

    /** 直播源单选（仅默认源生效）：自定义默认源优先；否则仅在内置直播源开启时走远程清单 / 内置兜底。 */
    private String resolveSource() {
        try {
            tv.wanban.service.market.SourceStore store =
                    tv.wanban.service.market.SourceStore.get(this);
            if (store != null) {
                String custom = store.customLiveDefaultUrl();
                if (custom != null && !custom.isEmpty()) return custom;
                /* 内置直播源被关闭时不得回落到远程清单 / DEFAULT_SOURCE，否则关源开关不生效。 */
                if (!store.liveBuiltinEnabled() || !store.hasEnabledLive()) return "";
            }
        } catch (RuntimeException ignored) {
            /* 源存储不可用时继续走内置链路 */
        }
        String manifest = fetchText(LiveProbeConfig.MANIFEST_URL, MAX_MANIFEST_BYTES);
        if (manifest == null) manifest = fetchText(LiveProbeConfig.PROXY_URL, MAX_MANIFEST_BYTES);
        if (manifest != null) {
            try {
                String source = LiveProbeConfig.parseSource(manifest, new ArrayList<String>());
                if (source != null) return source;
            } catch (Exception error) {
                Log.w(TAG, "bad manifest: " + error.getMessage());
            }
        }
        return LiveProbeConfig.DEFAULT_SOURCE;
    }

    /** 拉 m3u 文本；失败时对 raw.githubusercontent.com 源试 gh-proxy 镜像。 */
    private static String fetchSourceText(String source) {
        String text = fetchText(source, MAX_M3U_BYTES);
        if (LiveProbeConfig.looksLikePlaylist(text)) return text;
        String mirror = LiveProbeConfig.proxyMirror(source);
        if (mirror != null) {
            text = fetchText(mirror, MAX_M3U_BYTES);
            if (LiveProbeConfig.looksLikePlaylist(text)) return text;
        }
        return null;
    }

    /** 主线程应用频道列表：首次（缓存或在线）开始播放，后续刷新不打断当前播放。 */
    private void applyChannels(List<LiveProbeConfig.Channel> parsed, boolean fromCache) {
        String prevId = index >= 0 && index < channels.size() ? channels.get(index).id : null;
        channels.clear();
        channels.addAll(parsed);
        if (prevId == null) {
            int restored = prefs == null ? -1 : findChannelById(prefs.getString(PREF_LAST_ID, ""));
            index = restored >= 0 ? restored : 0;
            rebuildGroups();
            playCurrent(fromCache ? "缓存源" : "在线源");
            return;
        }
        int same = findChannelById(prevId);
        if (same >= 0) index = same;
        else if (index >= channels.size()) index = channels.size() - 1;
        rebuildGroups();
        if (listOpen) {
            nav.syncToPlaying();
            panel.invalidate();
        } else {
            setStatus(statusLine("源已更新 · 共 " + channels.size() + " 个频道"));
        }
    }

    /** 按首次出现顺序收集分组名（与 {@link #groupMembers()} 一一对应）。 */
    private List<String> groupNames() {
        return new ArrayList<String>(groupMap().keySet());
    }

    /** 与 {@link #groupNames()} 对应的频道下标数组。 */
    private List<int[]> groupMembers() {
        List<int[]> out = new ArrayList<int[]>();
        for (List<Integer> list : groupMap().values()) {
            int[] arr = new int[list.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = list.get(i);
            out.add(arr);
        }
        return out;
    }

    private LinkedHashMap<String, List<Integer>> groupMap() {
        LinkedHashMap<String, List<Integer>> map = new LinkedHashMap<String, List<Integer>>();
        List<Integer> recent=new ArrayList<>();
        if(history!=null)for(String id:history.ids()){int i=findChannelById(id);if(i>=0)recent.add(i);}
        if(!recent.isEmpty())map.put("最近看过",recent);
        for (int i = 0; i < channels.size(); i++) {
            String name = channels.get(i).group;
            List<Integer> list = map.get(name);
            if (list == null) {
                list = new ArrayList<Integer>();
                map.put(name, list);
            }
            list.add(i);
        }
        return map;
    }

    private void rebuildGroups() {
        nav.setGroups(groupNames(), groupMembers(), index);
    }

    private int findChannelById(String id) {
        if (id == null || id.isEmpty()) return -1;
        for (int i = 0; i < channels.size(); i++) {
            if (id.equals(channels.get(i).id)) return i;
        }
        return -1;
    }

    /* ===================== 节目单弹层绘制 ===================== */

    /** 左半屏节目单；右半屏保留原播放画面，不绘制遮罩。 */
    private final class ChannelListPanel extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float panelLeft,panelRight,panelTop,listTop,listBottom,split,rowHeight,downX,downY,lastY;
        private int drawnRows,groupFirst,rowFirst,pressedTarget=-1;
        private boolean dragging,touchGroups;
        @Override public boolean onTouchEvent(android.view.MotionEvent event){
            float x=event.getX(),y=event.getY();int action=event.getActionMasked();
            if(action==android.view.MotionEvent.ACTION_DOWN){
                downX=x;downY=lastY=y;dragging=false;touchGroups=x<split;
                pressedTarget=touchTarget(x,y);return true;
            }
            if(action==android.view.MotionEvent.ACTION_MOVE){
                if(Math.hypot(x-downX,y-downY)>dp(10))dragging=true;
                if(dragging&&Math.abs(y-lastY)>=rowHeight){
                    if(touchGroups)nav.left();else nav.right();
                    if(y<lastY)nav.down();else nav.up();lastY=y;invalidate();
                }
                return true;
            }
            if(action==android.view.MotionEvent.ACTION_UP){
                int target=touchTarget(x,y);
                if(!dragging&&target==pressedTarget){
                    performClick();
                    if(target==-2)closeList();
                    else if(target>=100000)nav.pickGroup(target-100000);
                    else if(target>=0){int chosen=nav.pickChannel(target);if(chosen>=0){closeList();index=chosen;playCurrent("选台");}}
                    invalidate();
                }
                pressedTarget=-1;return true;
            }
            pressedTarget=-1;return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
        private int touchTarget(float x,float y){
            if(x<panelLeft||x>=panelRight||y<panelTop||y>=listBottom+dp(36))return -2;
            if(y<listTop)return x>panelRight-dp(72)?-2:-1;
            if(y>=listBottom)return -1;
            int r=(int)((y-listTop)/rowHeight);if(r<0||r>=drawnRows)return -1;
            if(x<split){int group=groupFirst+r;return group<nav.groupCount()?100000+group:-1;}
            int target=rowFirst+r;return target<nav.groupSize(nav.group())?target:-1;
        }

        ChannelListPanel() {
            super(LiveProbeActivity.this);
            setFocusable(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            float panelW = w * .5f;
            float panelH = h;
            float left = 0;
            float top = 0;
            float radius = dp(18);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(UiTokens.alpha(UiTokens.Colors.BG_ELEVATED, 94f));
            rect.set(left, top, left + panelW, top + panelH);
            c.drawRoundRect(rect, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
            rect.set(left + dp(0.5f), top + dp(0.5f), left + panelW - dp(0.5f), top + panelH - dp(0.5f));
            c.drawRoundRect(rect, radius, radius, paint);
            paint.setStyle(Paint.Style.FILL);

            float headH = dp(56);
            float footH = dp(36);
            float leftW = Math.min(dp(260),panelW*.30f);
            float contentTop = top + headH;
            float contentBottom = top + panelH - footH;
            float contentH = contentBottom - contentTop;
            float rowH = dp(48);
            int visibleRows = Math.max(1, (int) (contentH / rowH));
            panelLeft=left;panelRight=left+panelW;panelTop=top;listTop=contentTop;listBottom=contentBottom;
            split=left+leftW;rowHeight=rowH;drawnRows=visibleRows;
            int groupCount = nav.groupCount();
            boolean leftFocused = nav.pane() == LiveListNav.PANE_LEFT;
            boolean rightFocused = nav.pane() == LiveListNav.PANE_RIGHT;
            int groupCursor = nav.group();
            int rowCursor = nav.row();

            // 标题栏
            txt(c, "直播节目单", left + dp(24), top + headH / 2f, 18f,
                    UiTokens.Colors.TEXT_PRIMARY, true);
            txtRight(c,"关闭",left+panelW-dp(20),top+headH/2f,16f,UiTokens.Colors.TEXT_PRIMARY,false);
            paint.setColor(UiTokens.Colors.BORDER_SUBTLE);
            c.drawRect(left + dp(16), contentTop, left + panelW - dp(16), contentTop + dp(1), paint);

            c.save();
            c.clipRect(left, contentTop, left + panelW, contentBottom);

            // 左栏：分组（焦点在此栏时当前组带主色焦点框；焦点在右栏时只做选中底）
            int groupScroll = clamp(groupCursor - (visibleRows - 1) / 2, 0, Math.max(0, groupCount - visibleRows));
            groupFirst=groupScroll;
            for (int i = 0; i < visibleRows; i++) {
                int gi = groupScroll + i;
                if (gi >= groupCount) break;
                float y = contentTop + i * rowH;
                boolean active = gi == groupCursor;
                if (active) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(leftFocused ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_SELECTED);
                    rect.set(left + dp(8), y + dp(3), left + leftW - dp(8), y + rowH - dp(3));
                    c.drawRoundRect(rect, dp(10), dp(10), paint);
                    if (leftFocused) {
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(dp(2));
                        paint.setColor(0xfff4f7fb);
                        rect.set(left + dp(9), y + dp(4), left + leftW - dp(9), y + rowH - dp(4));
                        c.drawRoundRect(rect, dp(9), dp(9), paint);
                        paint.setStyle(Paint.Style.FILL);
                    }
                }
                txt(c, fit(nav.groupName(gi), leftW - dp(24) - dp(48), 16f), left + dp(24), y + rowH / 2f, 16f,
                        active ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY, active);
                txtRight(c, String.valueOf(nav.groupSize(gi)), left + leftW - dp(20), y + rowH / 2f, 14f,
                        UiTokens.Colors.TEXT_TERTIARY, false);
            }
            paint.setColor(UiTokens.Colors.BORDER_SUBTLE);
            c.drawRect(left + leftW, contentTop, left + leftW + dp(1), contentBottom, paint);

            // 右栏：当前分组的频道（焦点在右栏时高亮行带主色焦点框）
            float listLeft = left + leftW + dp(10);
            float listRight = left + panelW - dp(12);
            int total = nav.groupSize(groupCursor);
            if (total > 0) {
                int rowScroll = clamp(rowCursor - (visibleRows - 1) / 2, 0, Math.max(0, total - visibleRows));
                rowFirst=rowScroll;
                for (int i = 0; i < visibleRows; i++) {
                    int r = rowScroll + i;
                    if (r >= total) break;
                    float y = contentTop + i * rowH;
                    boolean selected = r == rowCursor;
                    int globalIdx = nav.channelIndex(groupCursor, r);
                    if (globalIdx < 0 || globalIdx >= channels.size()) continue;
                    LiveProbeConfig.Channel ch = channels.get(globalIdx);
                    boolean playing = globalIdx == index;
                    if (selected) {
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(rightFocused ? UiTokens.Colors.BG_FOCUS : UiTokens.Colors.BG_SELECTED);
                        rect.set(listLeft, y + dp(3), listRight, y + rowH - dp(3));
                        c.drawRoundRect(rect, dp(10), dp(10), paint);
                        if (rightFocused) {
                            paint.setStyle(Paint.Style.STROKE);
                            paint.setStrokeWidth(dp(2));
                            paint.setColor(0xfff4f7fb);
                            rect.set(listLeft + dp(1), y + dp(4), listRight - dp(1), y + rowH - dp(4));
                            c.drawRoundRect(rect, dp(9), dp(9), paint);
                            paint.setStyle(Paint.Style.FILL);
                        }
                    }
                    String marker = playing ? "▶" : String.valueOf(r + 1);
                    txt(c, marker, listLeft + dp(14), y + rowH / 2f, 14f,
                            playing ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_TERTIARY, playing);
                    float nameX = listLeft + dp(44);
                    float nameMax = listRight - nameX - (playing ? dp(76) : dp(12));
                    int nameColor = selected ? UiTokens.Colors.TEXT_PRIMARY
                            : (playing ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_SECONDARY);
                    txt(c, fit(ch.name, nameMax, 16f), nameX, y + rowH / 2f, 16f, nameColor,
                            selected || playing);
                    if (playing) {
                        txtRight(c, "播放中", listRight - dp(14), y + rowH / 2f, 14f,
                                UiTokens.Colors.BRAND_PRIMARY, false);
                    }
                }
            }
            c.restore();

            // 底部操作提示（面板内常驻：左栏选组 → 右栏选台）
            txt(c, fit("↑↓ 选择 · ←→ 分组/频道 · OK 播放 · 返回关闭", panelW-dp(48), 14f),
                    left + dp(24), contentBottom + footH / 2f, 14f, UiTokens.Colors.TEXT_TERTIARY, false);
        }

        private void txt(Canvas c, String s, float x, float centerY, float sizeDp, int color, boolean bold) {
            if (s == null || s.isEmpty()) return;
            paint.setTypeface(UiTokens.typefaceForWeight(bold ? 600 : 400));
            paint.setTextSize(dp(sizeDp));
            paint.setColor(color);
            paint.setTextAlign(Paint.Align.LEFT);
            Paint.FontMetrics fm = paint.getFontMetrics();
            c.drawText(s, x, centerY - (fm.ascent + fm.descent) / 2f, paint);
        }

        private void txtRight(Canvas c, String s, float rightX, float centerY, float sizeDp, int color, boolean bold) {
            if (s == null || s.isEmpty()) return;
            paint.setTypeface(UiTokens.typefaceForWeight(bold ? 600 : 400));
            paint.setTextSize(dp(sizeDp));
            paint.setColor(color);
            paint.setTextAlign(Paint.Align.RIGHT);
            Paint.FontMetrics fm = paint.getFontMetrics();
            c.drawText(s, rightX, centerY - (fm.ascent + fm.descent) / 2f, paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        private String fit(String s, float maxWidth, float sizeDp) {
            paint.setTypeface(UiTokens.typefaceForWeight(400));
            paint.setTextSize(dp(sizeDp));
            if (s == null) return "";
            if (paint.measureText(s) <= maxWidth) return s;
            String ellipsis = "…";
            float ellipsisW = paint.measureText(ellipsis);
            int count = paint.breakText(s, true, Math.max(0f, maxWidth - ellipsisW), null);
            return s.substring(0, Math.max(0, Math.min(count, s.length()))) + ellipsis;
        }
    }

    private static int clamp(int value, int min, int max) {
        return value < min ? min : (value > max ? max : value);
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    /* ===================== 网络与文件 ===================== */

    private static String fetchText(String url, long maxBytes) {
        HttpURLConnection connection = null;
        InputStream in = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", UA);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) return null;
            in = connection.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (out.size() + got > maxBytes) return null;
                out.write(buffer, 0, got);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.w(TAG, "fetch failed " + url + ": " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    private static String readText(File file) {
        if (file == null || !file.isFile()) return null;
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (out.size() + got > MAX_M3U_BYTES) return null;
                out.write(buffer, 0, got);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private static void writeText(File file, String text) {
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            File tmp = new File(file.getAbsolutePath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(text.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } finally {
                out.close();
            }
            if (file.exists()) //noinspection ResultOfMethodCallIgnored
                file.delete();
            if (!tmp.renameTo(file)) Log.w(TAG, "cache rename failed");
        } catch (IOException error) {
            Log.w(TAG, "cache write failed: " + error);
        }
    }
}
