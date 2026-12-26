package tv.wanban.arcade;

import android.app.Activity;
import android.content.Context;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.live.LiveProbeConfig;
import tv.wanban.service.market.MiniJson;
import tv.wanban.service.nes.NesLog;

/**
 * 直播解码最小验证页（临时探针，不进大厅/市场入口）。
 *
 * <p>只做一件事：从分发仓库 {@code wanban-apps/live-probe.json} 拉取 m3u8 链接，用系统
 * {@link VideoView}（底层 framework MediaPlayer）全屏试播，供电视实测 HLS 兼容性。
 * 宿主代码与资源不包含任何 m3u8 流地址；遥控器 ↑↓/←→ 换台、OK 重播、Back 退出。
 *
 * <p>启动命令：{@code adb shell am start -n tv.wanban.arcade/.arcade.LiveProbeActivity}
 */
public final class LiveProbeActivity extends Activity {
    private static final String TAG = "WanbanLiveProbe";
    private static final String UA = "WanbanTV/" + BuildConfig.VERSION_NAME;
    private static final long MAX_BYTES = 256L * 1024L;

    private VideoView video;
    private TextView status;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final List<LiveProbeConfig.Channel> channels = new ArrayList<LiveProbeConfig.Channel>();
    private int index = 0;
    private AudioManager audio;
    private boolean audioFocused;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        NesLog.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(UiTokens.Colors.BG_BASE);
        video = new VideoView(this);
        root.addView(video, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        status = new TextView(this);
        status.setTextColor(UiTokens.Colors.TEXT_PRIMARY);
        status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f);
        status.setBackgroundColor(UiTokens.Colors.OVERLAY_SCRIM);
        int pad = dp(20);
        status.setPadding(pad, dp(12), pad, dp(12));
        status.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(status, statusParams);
        setContentView(root);

        video.setOnPreparedListener(mp -> {
            mp.setVolume(1f, 1f);
            playCurrent("播放中");
        });
        video.setOnErrorListener((mp, what, extra) -> {
            setStatus("播放失败 what=" + what + " extra=" + extra + " · OK 重试 · ↑↓ 换台");
            Log.w(TAG, "VideoView error what=" + what + " extra=" + extra + " url=" + currentUrl());
            return true;
        });
        video.setOnInfoListener((mp, what, extra) -> {
            if (what == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START) setStatus("缓冲中…");
            else if (what == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END) setStatus("播放中");
            return false;
        });

        setStatus("正在拉取分发清单…");
        loadManifest();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
                finish();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
                step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_BUTTON_A:
                playCurrent("重播");
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    protected void onDestroy() {
        pool.shutdownNow();
        if (video != null) video.stopPlayback();
        releaseAudioFocus();
        super.onDestroy();
    }

    private void step(int delta) {
        if (channels.isEmpty()) return;
        index = (index + delta + channels.size()) % channels.size();
        playCurrent("换台");
    }

    private String currentUrl() {
        return index >= 0 && index < channels.size() ? channels.get(index).url : "";
    }

    private void playCurrent(String verb) {
        if (channels.isEmpty()) return;
        requestAudio();
        LiveProbeConfig.Channel ch = channels.get(index);
        setStatus("[" + (index + 1) + "/" + channels.size() + "] " + ch.name
                + " · " + verb + " · ↑↓ 换台 · OK 重播 · Back 退出");
        video.setVideoPath(ch.url);
        video.start();
    }

    private void setStatus(String text) {
        final String value = text;
        main.post(() -> status.setText(value));
    }

    private void requestAudio() {
        if (audio == null || audioFocused) return;
        audio.requestAudioFocus(null, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN);
        audioFocused = true;
    }

    private void releaseAudioFocus() {
        if (audio != null && audioFocused) {
            audio.abandonAudioFocus(null);
            audioFocused = false;
        }
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private void loadManifest() {
        pool.execute(() -> {
            File cache = new File(new File(getFilesDir(), "live"), "probe.json");
            String cached = readText(cache);
            if (cached != null) applyManifest(cached, true);
            String remote = fetch(LiveProbeConfig.MANIFEST_URL);
            if (remote == null) remote = fetch(LiveProbeConfig.PROXY_URL);
            if (remote != null) {
                writeText(cache, remote);
                applyManifest(remote, false);
            } else if (cached == null) {
                setStatus("清单拉取失败（raw 与代理均不通）· Back 退出");
            }
        });
    }

    private void applyManifest(String json, boolean fromCache) {
        List<String> warnings = new ArrayList<String>();
        try {
            List<LiveProbeConfig.Channel> parsed = LiveProbeConfig.parse(json, warnings);
            for (String w : warnings) Log.w(TAG, w);
            if (parsed.isEmpty()) return;
            main.post(() -> {
                boolean first = channels.isEmpty();
                channels.clear();
                channels.addAll(parsed);
                if (index >= channels.size()) index = 0;
                if (first) playCurrent(fromCache ? "缓存清单" : "在线清单");
                else setStatus("清单已更新 · 共 " + channels.size() + " 条");
            });
        } catch (Exception error) {
            Log.w(TAG, "bad manifest: " + error.getMessage());
        }
    }

    private static String fetch(String url) {
        HttpURLConnection connection = null;
        InputStream in = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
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
                if (out.size() + got > MAX_BYTES) return null;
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
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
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
