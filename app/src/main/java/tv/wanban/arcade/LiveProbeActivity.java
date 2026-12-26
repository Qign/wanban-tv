package tv.wanban.arcade;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.wanban.core.ui.UiTokens;
import tv.wanban.service.live.LiveProbeConfig;
import tv.wanban.service.nes.NesLog;

/**
 * 直播播放页（v0.5.3.3：直播源改为 m3u 节目单 + OK 弹出节目单手动选台）。
 *
 * <p>只从分发仓库 {@code wanban-apps/live-probe.json}（v2）取 m3u 源地址（内置兜底），本地解析 m3u 并按
 * group-title 分组，系统 {@link VideoView} 全屏播放。宿主代码与资源不包含任何 m3u8 流地址。
 * 列表关闭时 ↑↓/←→ 换台、OK 打开节目单、Back 返回大厅；节目单打开时 ↑↓ 选台、←→ 切分组、
 * OK 确认换台并关闭、Back 关闭。
 */
public final class LiveProbeActivity extends Activity {
    private static final String TAG = "WanbanLiveProbe";
    private static final String UA = "WanbanTV/" + BuildConfig.VERSION_NAME;
    private static final long MAX_MANIFEST_BYTES = 256L * 1024L;
    private static final long MAX_M3U_BYTES = 2L * 1024L * 1024L;
    private static final String CACHE_DIR = "live";
    private static final String CACHE_FILE = "iptv.m3u";
    private static final String PREFS = "live";
    private static final String PREF_LAST_ID = "last_channel_id";

    private VideoView video;
    private TextView status;
    private ChannelListPanel panel;
    private SharedPreferences prefs;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final List<LiveProbeConfig.Channel> channels = new ArrayList<LiveProbeConfig.Channel>();
    private final List<ChannelGroup> groups = new ArrayList<ChannelGroup>();
    private int index = 0;
    private int groupCursor = 0;
    private int rowCursor = 0;
    private boolean listOpen = false;
    private boolean loading = false;
    private AudioManager audio;
    private boolean audioFocused;

    /** 节目单分组：名称 + 该组频道在 {@link #channels} 里的下标（按下标回查频道，刷新源后不持有旧对象）。 */
    private static final class ChannelGroup {
        final String name;
        final List<Integer> indices = new ArrayList<Integer>();

        ChannelGroup(String name) {
            this.name = name;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        NesLog.init(this);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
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
        setContentView(root);

        video.setOnPreparedListener(mp -> {
            mp.setVolume(1f, 1f);
            // 不能再调 playCurrent/setVideoPath：VideoView 内部在 onPrepared 回调返回后
            // 会接着调 mMediaPlayer.getVideoWidth()，重建播放器会让该调用抛 IllegalStateException。
            if (!listOpen) setStatus(statusLine("播放中"));
        });
        video.setOnErrorListener((mp, what, extra) -> {
            if (!listOpen) setStatus(statusLine("播放失败 · OK 重试 · ↑↓ 换台"));
            Log.w(TAG, "VideoView error what=" + what + " extra=" + extra + " url=" + currentUrl());
            return true;
        });
        video.setOnInfoListener((mp, what, extra) -> {
            if (listOpen) return false;
            if (what == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START) setStatus(statusLine("缓冲中…"));
            else if (what == android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END) setStatus(statusLine("播放中"));
            return false;
        });

        setStatus("正在拉取直播源…");
        loadSource();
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
                if (listOpen) moveRow(-1);
                else step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (listOpen) moveRow(1);
                else step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (listOpen) moveGroup(-1);
                else step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (listOpen) moveGroup(1);
                else step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (listOpen) confirmPick();
                else openList();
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

    /* ===================== 节目单交互 ===================== */

    private void openList() {
        if (channels.isEmpty()) {
            if (!loading) loadSource();
            return;
        }
        syncCursorToPlaying();
        listOpen = true;
        status.setVisibility(View.INVISIBLE);
        panel.setVisibility(View.VISIBLE);
        panel.invalidate();
    }

    private void closeList() {
        listOpen = false;
        panel.setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
        setStatus(statusLine("播放中"));
    }

    private void moveRow(int delta) {
        if (groups.isEmpty()) return;
        int total = groups.get(groupCursor).indices.size();
        if (total <= 0) return;
        int next = rowCursor + delta;
        if (next < 0) next = 0;
        if (next >= total) next = total - 1;
        rowCursor = next;
        panel.invalidate();
    }

    private void moveGroup(int delta) {
        if (groups.isEmpty()) return;
        int size = groups.size();
        groupCursor = ((groupCursor + delta) % size + size) % size;
        ChannelGroup group = groups.get(groupCursor);
        int playingRow = group.indices.indexOf(index);
        rowCursor = playingRow >= 0 ? playingRow : 0;
        panel.invalidate();
    }

    private void confirmPick() {
        if (groups.isEmpty()) {
            closeList();
            return;
        }
        ChannelGroup group = groups.get(groupCursor);
        if (rowCursor < 0 || rowCursor >= group.indices.size()) {
            closeList();
            return;
        }
        index = group.indices.get(rowCursor);
        closeList();
        playCurrent("选台");
    }

    /** 把节目单光标定位到当前正在播放的频道（列表打开或源刷新后调用）。 */
    private void syncCursorToPlaying() {
        for (int gi = 0; gi < groups.size(); gi++) {
            int pos = groups.get(gi).indices.indexOf(index);
            if (pos >= 0) {
                groupCursor = gi;
                rowCursor = pos;
                return;
            }
        }
        groupCursor = 0;
        rowCursor = 0;
    }

    /* ===================== 播放与换台 ===================== */

    private void step(int delta) {
        if (channels.isEmpty()) return;
        index = (index + delta + channels.size()) % channels.size();
        playCurrent("换台");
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
        requestAudio();
        LiveProbeConfig.Channel ch = channels.get(index);
        if (prefs != null) prefs.edit().putString(PREF_LAST_ID, ch.id).apply();
        setStatus(statusLine(verb));
        try {
            video.setVideoPath(ch.url);
            video.start();
        } catch (Throwable error) {
            Log.w(TAG, "play failed url=" + ch.url + ": " + error);
            setStatus("播放启动失败：" + error.getMessage() + " · OK 重试 · Back 返回大厅");
        }
    }

    private void setStatus(String text) {
        final String value = text;
        main.post(() -> status.setText(value));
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
            if (cached != null && looksLikeM3u(cached)) {
                List<LiveProbeConfig.Channel> parsed = LiveProbeConfig.parseM3u(cached, new ArrayList<String>());
                if (!parsed.isEmpty()) runOnUiThread(() -> applyChannels(parsed, true));
            }
            String source = resolveSource();
            String text = fetchSourceText(source);
            if (text == null) {
                loading = false;
                runOnUiThread(() -> {
                    if (channels.isEmpty()) setStatus("直播源拉取失败 · OK 重试 · Back 返回大厅");
                });
                return;
            }
            List<LiveProbeConfig.Channel> parsed = LiveProbeConfig.parseM3u(text, new ArrayList<String>());
            if (parsed.isEmpty()) {
                loading = false;
                runOnUiThread(() -> {
                    if (channels.isEmpty()) setStatus("直播源无可用频道 · OK 重试 · Back 返回大厅");
                });
                return;
            }
            if (!text.equals(cached)) writeText(cache, text);
            loading = false;
            runOnUiThread(() -> applyChannels(parsed, false));
        });
    }

    /** 远程清单 v2 的 source 优先；清单不可用/不合法时回落到内置默认源。 */
    private static String resolveSource() {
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
        if (looksLikeM3u(text)) return text;
        String mirror = LiveProbeConfig.proxyMirror(source);
        if (mirror != null) {
            text = fetchText(mirror, MAX_M3U_BYTES);
            if (looksLikeM3u(text)) return text;
        }
        return null;
    }

    private static boolean looksLikeM3u(String text) {
        return text != null && (text.contains("#EXTM3U") || text.contains("#EXTINF"));
    }

    /** 主线程应用频道列表：首次（缓存或在线）开始播放，后续刷新不打断当前播放。 */
    private void applyChannels(List<LiveProbeConfig.Channel> parsed, boolean fromCache) {
        String prevId = index >= 0 && index < channels.size() ? channels.get(index).id : null;
        channels.clear();
        channels.addAll(parsed);
        rebuildGroups();
        if (prevId == null) {
            int restored = prefs == null ? -1 : findChannelById(prefs.getString(PREF_LAST_ID, ""));
            index = restored >= 0 ? restored : 0;
            playCurrent(fromCache ? "缓存源" : "在线源");
            return;
        }
        int same = findChannelById(prevId);
        if (same >= 0) index = same;
        else if (index >= channels.size()) index = channels.size() - 1;
        if (listOpen) {
            syncCursorToPlaying();
            panel.invalidate();
        } else {
            setStatus(statusLine("源已更新 · 共 " + channels.size() + " 个频道"));
        }
    }

    private void rebuildGroups() {
        groups.clear();
        LinkedHashMap<String, ChannelGroup> map = new LinkedHashMap<String, ChannelGroup>();
        for (int i = 0; i < channels.size(); i++) {
            String name = channels.get(i).group;
            ChannelGroup group = map.get(name);
            if (group == null) {
                group = new ChannelGroup(name);
                map.put(name, group);
                groups.add(group);
            }
            group.indices.add(i);
        }
    }

    private int findChannelById(String id) {
        if (id == null || id.isEmpty()) return -1;
        for (int i = 0; i < channels.size(); i++) {
            if (id.equals(channels.get(i).id)) return i;
        }
        return -1;
    }

    /* ===================== 节目单弹层绘制 ===================== */

    /** 左分组 + 右频道列表：全屏遮罩 + 面板，焦点态、滚动窗口都按当前光标实时计算。 */
    private final class ChannelListPanel extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        ChannelListPanel() {
            super(LiveProbeActivity.this);
            setFocusable(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            c.drawColor(UiTokens.alpha(UiTokens.Colors.OVERLAY_SCRIM, 70f));

            float panelW = Math.min(dp(820), w - dp(96));
            float panelH = h - dp(56);
            float left = (w - panelW) / 2f;
            float top = (h - panelH) / 2f;
            float radius = dp(18);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(UiTokens.Colors.BG_ELEVATED);
            rect.set(left, top, left + panelW, top + panelH);
            c.drawRoundRect(rect, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(UiTokens.Colors.BORDER_OUTLINE);
            rect.set(left + dp(0.5f), top + dp(0.5f), left + panelW - dp(0.5f), top + panelH - dp(0.5f));
            c.drawRoundRect(rect, radius, radius, paint);
            paint.setStyle(Paint.Style.FILL);

            float headH = dp(52);
            float footH = dp(32);
            float leftW = dp(176);
            float contentTop = top + headH;
            float contentBottom = top + panelH - footH;
            float contentH = contentBottom - contentTop;
            float rowH = dp(44);
            int visibleRows = Math.max(1, (int) (contentH / rowH));
            int totalChannels = channels.size();

            // 标题栏
            txt(c, "直播节目单", left + dp(24), top + headH / 2f, 14f,
                    UiTokens.Colors.TEXT_PRIMARY, true);
            txtRight(c, "共 " + totalChannels + " 个频道 · " + groups.size() + " 个分组",
                    left + panelW - dp(24), top + headH / 2f, 12f, UiTokens.Colors.TEXT_TERTIARY, false);
            paint.setColor(UiTokens.Colors.BORDER_SUBTLE);
            c.drawRect(left + dp(16), contentTop, left + panelW - dp(16), contentTop + dp(1), paint);

            c.save();
            c.clipRect(left, contentTop, left + panelW, contentBottom);

            // 左侧分组列
            int groupScroll = clamp(groupCursor - (visibleRows - 1) / 2, 0, Math.max(0, groups.size() - visibleRows));
            for (int i = 0; i < visibleRows; i++) {
                int gi = groupScroll + i;
                if (gi >= groups.size()) break;
                float y = contentTop + i * rowH;
                boolean active = gi == groupCursor;
                if (active) {
                    paint.setColor(UiTokens.Colors.BG_SELECTED);
                    rect.set(left + dp(8), y + dp(3), left + leftW - dp(8), y + rowH - dp(3));
                    c.drawRoundRect(rect, dp(10), dp(10), paint);
                }
                ChannelGroup group = groups.get(gi);
                txt(c, group.name, left + dp(24), y + rowH / 2f, 14f,
                        active ? UiTokens.Colors.TEXT_PRIMARY : UiTokens.Colors.TEXT_SECONDARY, active);
                txtRight(c, String.valueOf(group.indices.size()), left + leftW - dp(20), y + rowH / 2f, 12f,
                        UiTokens.Colors.TEXT_TERTIARY, false);
            }
            paint.setColor(UiTokens.Colors.BORDER_SUBTLE);
            c.drawRect(left + leftW, contentTop, left + leftW + dp(1), contentBottom, paint);

            // 右侧频道列
            float listLeft = left + leftW + dp(10);
            float listRight = left + panelW - dp(12);
            if (!groups.isEmpty()) {
                ChannelGroup group = groups.get(clamp(groupCursor, 0, groups.size() - 1));
                int total = group.indices.size();
                int rowScroll = clamp(rowCursor - (visibleRows - 1) / 2, 0, Math.max(0, total - visibleRows));
                for (int i = 0; i < visibleRows; i++) {
                    int r = rowScroll + i;
                    if (r >= total) break;
                    float y = contentTop + i * rowH;
                    boolean focused = r == rowCursor;
                    int globalIdx = group.indices.get(r);
                    if (globalIdx < 0 || globalIdx >= channels.size()) continue;
                    LiveProbeConfig.Channel ch = channels.get(globalIdx);
                    boolean playing = globalIdx == index;
                    if (focused) {
                        paint.setColor(UiTokens.Colors.BG_FOCUS);
                        rect.set(listLeft, y + dp(3), listRight, y + rowH - dp(3));
                        c.drawRoundRect(rect, dp(10), dp(10), paint);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(dp(2));
                        paint.setColor(UiTokens.Colors.BRAND_PRIMARY);
                        rect.set(listLeft + dp(1), y + dp(4), listRight - dp(1), y + rowH - dp(4));
                        c.drawRoundRect(rect, dp(9), dp(9), paint);
                        paint.setStyle(Paint.Style.FILL);
                    }
                    String marker = playing ? "▶" : String.valueOf(r + 1);
                    txt(c, marker, listLeft + dp(12), y + rowH / 2f, 12f,
                            playing ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_TERTIARY, playing);
                    float nameX = listLeft + dp(40);
                    float nameMax = listRight - nameX - (playing ? dp(66) : dp(10));
                    int nameColor = focused ? UiTokens.Colors.TEXT_PRIMARY
                            : (playing ? UiTokens.Colors.BRAND_PRIMARY : UiTokens.Colors.TEXT_SECONDARY);
                    txt(c, fit(ch.name, nameMax, 14f), nameX, y + rowH / 2f, 14f, nameColor, focused);
                    if (playing) {
                        txtRight(c, "播放中", listRight - dp(12), y + rowH / 2f, 12f,
                                UiTokens.Colors.BRAND_PRIMARY, false);
                    }
                }
            }
            c.restore();

            // 底部操作提示
            txt(c, "↑↓ 选台 · ←→ 切分组 · OK 确认换台 · Back 关闭",
                    left + dp(24), contentBottom + footH / 2f, 12f, UiTokens.Colors.TEXT_TERTIARY, false);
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
