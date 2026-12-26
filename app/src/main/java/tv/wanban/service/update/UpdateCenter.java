package tv.wanban.service.update;

import tv.wanban.arcade.BuildConfig;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import tv.wanban.core.hall.ArcadeView;

/**
 * v0.4.1：版本与更新的唯一状态机 + 唯一网络/下载入口。
 *
 * <p>做成进程级单例的原因就是需求第 4 条：切 Tab、离开更新页不能打断下载，回来还得
 * 看得见进度。View 只是订阅者——{@link ArcadeView} 附着时 add、脱离时 remove，不持有
 * 生命周期更长的引用。
 *
 * <p>检查与下载都跑在单线程池里，同一时刻只有一件事在途（重复按 OK 不叠加线程）。
 */
public final class UpdateCenter {
    static final String PREF_CHANNEL = "update_channel";
    static final String PREF_AUTO = "update_auto_check";
    static final String PREF_LAST_CHECK = "update_last_check";
    /* 上次「发现新版本」的那条 release：进程被杀后还能把卡片画出来，按钮给「重新下载」。 */
    static final String PREF_RELEASE_VERSION = "update_release_version";
    static final String PREF_RELEASE_DATE = "update_release_date";
    static final String PREF_RELEASE_URL = "update_release_url";
    static final String PREF_RELEASE_SIZE = "update_release_size";
    static final String PREF_RELEASE_NOTES = "update_release_notes";
    static final String PREF_RELEASE_CHANNEL = "update_release_channel";
    static final String PREF_RELEASE_BODY = "update_release_body";
    /* FR-63：当前已安装版本对应的 GitHub Release body 缓存（已最新态也可查看当前版本更新说明）。 */
    static final String PREF_CURRENT_BODY = "update_current_body";
    static final String PREF_CURRENT_BODY_VERSION = "update_current_body_version";

    /** 自动检查的默认值：跟着设计稿「每日首次启动时检查」走，默认开。 */
    static final boolean AUTO_CHECK_DEFAULT = true;

    private static final int TIMEOUT_MS = 8000;
    private static final int MAX_BODY = 128 * 1024;

    public interface Listener {
        void onUpdateState(UpdateState state);
    }

    private static UpdateCenter instance;

    public static synchronized UpdateCenter get(Context context) {
        if (instance == null) instance = new UpdateCenter(context.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();
    private final UpdateDownloader downloader = new UpdateDownloader();
    private final AtomicBoolean checking = new AtomicBoolean(false);

    public volatile UpdateState state = UpdateState.initial();

    private UpdateCenter(Context app) {
        this.app = app;
        this.prefs = app.getSharedPreferences("wanban_local", Context.MODE_PRIVATE);
        /* 进程退出即中断下载：上次留下的半截包没用了，先清掉再按磁盘实际情况恢复状态。 */
        downloader.clearPartial(app.getFilesDir());
        restoreRelease();
    }

    /* ---------------- 上次发现的版本（跨进程） ---------------- */

    /** 记下「发现新版本」的 release，供进程重启后重画卡片。 */
    private void saveRelease(ReleaseInfo info) {
        if (info == null) return;
        StringBuilder notes = new StringBuilder();
        for (String note : info.notes) {
            if (notes.length() > 0) notes.append('\n');
            notes.append(note);
        }
        prefs.edit()
                .putString(PREF_RELEASE_VERSION, info.version)
                .putString(PREF_RELEASE_DATE, info.publishedDate)
                .putString(PREF_RELEASE_URL, info.apkUrl)
                .putLong(PREF_RELEASE_SIZE, info.apkSize)
                .putString(PREF_RELEASE_NOTES, notes.toString())
                .putString(PREF_RELEASE_CHANNEL, info.channel.id())
                .putString(PREF_RELEASE_BODY, info.body)
                .apply();
    }

    private void clearRelease() {
        prefs.edit()
                .remove(PREF_RELEASE_VERSION)
                .remove(PREF_RELEASE_DATE)
                .remove(PREF_RELEASE_URL)
                .remove(PREF_RELEASE_SIZE)
                .remove(PREF_RELEASE_NOTES)
                .remove(PREF_RELEASE_CHANNEL)
                .remove(PREF_RELEASE_BODY)
                .apply();
    }

    /**
     * 启动时按持久化的 release 还原状态：包已落盘 → READY（安装更新）；
     * 上次下载被进程退出打断 → FAILED + 保留 release（重新下载）。
     */
    private void restoreRelease() {
        String version = prefs.getString(PREF_RELEASE_VERSION, "");
        String url = prefs.getString(PREF_RELEASE_URL, "");
        if (version.isEmpty() || url.isEmpty()) return;
        if (GitHubUpdater.compareDigits(GitHubUpdater.parse(version),
                GitHubUpdater.parse(BuildConfig.VERSION_NAME)) <= 0) {
            /* 这条更新已经装上了（或本地版本已经追平），别再提示。 */
            clearRelease();
            return;
        }
        java.util.List<String> notes = new java.util.ArrayList<String>();
        for (String note : prefs.getString(PREF_RELEASE_NOTES, "").split("\n")) {
            if (!note.trim().isEmpty()) notes.add(note.trim());
        }
        ReleaseInfo info = ReleaseInfo.of(version, prefs.getString(PREF_RELEASE_DATE, ""), notes,
                prefs.getString(PREF_RELEASE_BODY, ""), url,
                prefs.getLong(PREF_RELEASE_SIZE, 0L),
                UpdateChannel.of(prefs.getString(PREF_RELEASE_CHANNEL, UpdateChannel.STABLE.id())));
        UpdateState restored = UpdateState.initial().toFound(info, lastCheckAt());
        File apk = apkFile();
        if (apk != null) {
            state = restored.toDownloading().toReady(apk.lastModified());
        } else {
            state = restored.toFailed(REASON_INTERRUPTED, System.currentTimeMillis());
        }
    }

    /** 上次下载被进程退出中断时的文案（复用设计稿「重新下载」按钮）。 */
    public static final String REASON_INTERRUPTED = "上次下载未完成，请重新下载";

    /* ---------------- 订阅 ---------------- */

    public UpdateState state() {
        return state;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    void removeListener(Listener listener) {
        if (listener != null) listeners.remove(listener);
    }

    private void publish(UpdateState next) {
        if (next == null) return;
        state = next;
        main.post(new Runnable() {
            @Override public void run() {
                UpdateState snapshot = state;
                for (Listener listener : listeners) listener.onUpdateState(snapshot);
            }
        });
    }

    /* ---------------- 通道 / 开关 ---------------- */

    public UpdateChannel channel() {
        return UpdateChannel.of(prefs.getString(PREF_CHANNEL, UpdateChannel.STABLE.id()));
    }

    /** 只有可用通道才能被选中；Beta 已开放，当前两条通道都可选。 */
    public boolean setChannel(UpdateChannel channel) {
        if (channel == null || !channel.selectable()) return false;
        prefs.edit().putString(PREF_CHANNEL, channel.id()).apply();
        return true;
    }

    /** 在当前通道上切一下（遥控器左右 / OK 用）；切不动就原样返回。 */
    UpdateChannel toggleChannel() {
        UpdateChannel next = channel().toggle();
        setChannel(next);
        return channel();
    }

    public boolean autoCheck() {
        return prefs.getBoolean(PREF_AUTO, AUTO_CHECK_DEFAULT);
    }

    public void setAutoCheck(boolean on) {
        prefs.edit().putBoolean(PREF_AUTO, on).apply();
    }

    long lastCheckAt() {
        return prefs.getLong(PREF_LAST_CHECK, 0L);
    }

    /** 上次检查时间文案；没查过返回空串，由界面显示「—」。 */
    public String lastCheckText() {
        long at = lastCheckAt();
        if (at <= 0L) return "";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(at));
    }

    /* ---------------- 检查 ---------------- */

    /** 自动检查：只在「今天还没查过」时联网，避免每次启动都打 GitHub。 */
    public void checkIfDueOnLaunch() {
        if (!autoCheck()) return;
        if (checkedToday()) return;
        checkNow();
    }

    boolean checkedToday() {
        long at = lastCheckAt();
        if (at <= 0L) return false;
        String day = new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date(at));
        return day.equals(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()));
    }

    /** 手动/自动检查的入口；返回 false 表示已有一次在途，本次忽略。 */
    public boolean checkNow() {
        if (downloader.running()) return false;
        if (!checking.compareAndSet(false, true)) return false;
        publish(state.toChecking());
        pool.execute(new Runnable() {
            @Override public void run() {
                UpdateState next;
                try {
                    UpdateChannel channel = channel();
                    String body = fetch(GitHubUpdater.checkUrl(channel));
                    long now = System.currentTimeMillis();
                    if (body == null) {
                        next = state.toFailed(GitHubUpdater.TEXT_FAILED, now);
                    } else {
                        ReleaseInfo info = channel == UpdateChannel.BETA
                                ? ReleaseInfo.parseList(body, channel)
                                : ReleaseInfo.parse(body, channel);
                        if (info == null) {
                            next = state.toFailed("更新信息解析失败，请稍后重试", now);
                        } else {
                            int compare = GitHubUpdater.compareDigits(GitHubUpdater.parse(info.version),
                                    GitHubUpdater.parse(BuildConfig.VERSION_NAME));
                            if (compare > 0) {
                                next = state.toFound(info, now);
                                saveRelease(info);
                            } else {
                                next = state.toLatest(info.version, now);
                                /* 远端已经不新了（比如本地装了更新版），历史记录一并作废。 */
                                clearRelease();
                            }
                        }
                    }
                    prefs.edit().putLong(PREF_LAST_CHECK, now).apply();
                    cacheCurrentVersionBody(channel, body);
                } catch (Throwable error) {
                    next = state.toFailed(GitHubUpdater.TEXT_FAILED, System.currentTimeMillis());
                }
                checking.set(false);
                publish(next);
            }
        });
        return true;
    }

    /* ---------------- 下载 ---------------- */

    /** FOUND → DOWNLOADING；其它状态忽略（重复点不会叠线程）。 */
    public boolean startDownload() {
        UpdateState current = state;
        if (current.phase == UpdatePhase.DOWNLOADING || downloader.running()) return false;
        ReleaseInfo info = current.release;
        if (info == null || !info.hasApk()) return false;
        publish(current.toDownloading());
        pool.execute(new Runnable() {
            @Override public void run() {
                String error = downloader.download(app.getFilesDir(), info,
                        new UpdateDownloader.Progress() {
                            @Override public void onProgress(long done, long total, long elapsed) {
                                publish(state.withProgress(done, total, elapsed));
                            }
                        });
                if (error == null) {
                    publish(state.toReady(System.currentTimeMillis()));
                } else {
                    publish(state.toFailed(error, System.currentTimeMillis()));
                }
            }
        });
        return true;
    }

    /** 0.5.2.8 反馈 6：下载中在版本更新页取消下载（设置页跨包调用）。 */
    public void cancelDownload() {
        downloader.cancel();
    }

    boolean downloading() {
        return downloader.running();
    }

    /** 已下载好的安装包；不存在返回 null。 */
    public File apkFile() {
        File apk = downloader.apkFile(app.getFilesDir());
        return apk.exists() ? apk : null;
    }

    /** 进程重启后磁盘上可能还留着上次的包，第一次进页面时据此纠正一下状态。 */
    public void syncReadyFromDisk() {
        if (state.phase == UpdatePhase.READY) return;
        if (state.phase == UpdatePhase.DOWNLOADING) return;
        File apk = apkFile();
        if (apk == null) return;
        ReleaseInfo info = state.release;
        if (info == null) return;
        publish(state.toReady(apk.lastModified()));
    }

    /**
     * FR-63：拉取并缓存当前已安装版本对应的 GitHub Release body（best-effort，拿不到不阻塞主状态）。
     * 纯逻辑拆成可测的缓存读写 + 后台尽力拉取。
     */
    private void cacheCurrentVersionBody(UpdateChannel channel, String latestBodyJson) {
        try {
            String local = BuildConfig.VERSION_NAME;
            /* 若本次拉到的就是本地版本（已最新态），直接落盘省一次请求。 */
            ReleaseInfo parsedLatest = channel == UpdateChannel.BETA
                    ? ReleaseInfo.parseList(latestBodyJson, channel)
                    : ReleaseInfo.parse(latestBodyJson, channel);
            if (parsedLatest != null && local.equals(parsedLatest.version)
                    && parsedLatest.noteItemCount() > 0) {
                saveCurrentBody(local, parsedLatest.body);
                return;
            }
            if (hasCurrentVersionNotes()) return; // 已有缓存不重复拉
            String tagJson = fetch(GitHubUpdater.tagUrl(local));
            ReleaseInfo localInfo = ReleaseInfo.parse(tagJson, channel);
            if (localInfo != null && local.equals(localInfo.version) && localInfo.noteItemCount() > 0) {
                saveCurrentBody(local, localInfo.body);
            }
        } catch (Throwable ignored) {
            /* 当前版本说明属增强信息，失败不影响版本检测结果 */
        }
    }

    private void saveCurrentBody(String version, String body) {
        if (body == null || body.isEmpty()) return;
        prefs.edit().putString(PREF_CURRENT_BODY, body)
                .putString(PREF_CURRENT_BODY_VERSION, version).apply();
    }

    /** 当前已安装版本的完整更新说明（缓存命中且非空才返回）。 */
    public ReleaseInfo currentVersionRelease() {
        String cachedVersion = prefs.getString(PREF_CURRENT_BODY_VERSION, "");
        String body = prefs.getString(PREF_CURRENT_BODY, "");
        if (body == null || body.isEmpty()) return null;
        if (!BuildConfig.VERSION_NAME.equals(cachedVersion)) return null;
        ReleaseInfo info = ReleaseInfo.of(BuildConfig.VERSION_NAME, "", null, body, "", 0L, channel());
        return info.noteItemCount() > 0 ? info : null;
    }

    public boolean hasCurrentVersionNotes() {
        return currentVersionRelease() != null;
    }

    /* ---------------- 网络 ---------------- */

    private static String fetch(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", GitHubUpdater.USER_AGENT);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            InputStream in = connection.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int got;
                while ((got = in.read(buffer)) > 0) {
                    out.write(buffer, 0, got);
                    if (out.size() >= MAX_BODY) break;
                }
                return out.toString("UTF-8");
            } finally {
                in.close();
            }
        } catch (Exception error) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
