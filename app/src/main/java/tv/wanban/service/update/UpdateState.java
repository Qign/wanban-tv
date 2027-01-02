package tv.wanban.service.update;

import java.util.Locale;

/**
 * v0.4.1：版本与更新页的状态快照（不可变）。
 *
 * <p>为什么单独抽一个不可变快照：下载进度来自后台线程，界面在主线程按帧读；如果拿
 * 一堆可变字段互相读，很容易读到「进度比总量还大」这种中间态。这里每次状态迁移都
 * 产出一个新对象，{@link UpdateCenter} 只做整体替换，界面永远看到自洽的一组值。
 *
 * <p>所有格式化（大小 / 剩余时间 / 增量描述）都是纯函数，可脱机单测。
 */
public final class UpdateState {
    public final UpdatePhase phase;
    /** 有新版本时才非 null。 */
    public final ReleaseInfo release;
    /** 本次下载声明的总字节数（优先取服务端 Content-Length，拿不到退回 release.apkSize）。 */
    public final long totalBytes;
    /** 已下载字节数。 */
    public final long doneBytes;
    /** 下载已耗时（毫秒），用于估算剩余时间。 */
    final long elapsedMs;
    /** 检查完成时间（毫秒）；0 表示还没查过。 */
    final long checkedAt;
    /** 安装包下载完成时间（毫秒）；0 表示没有。 */
    public final long downloadedAt;
    /** 失败原因（给人看的一句话）。 */
    public final String detail;

    private UpdateState(UpdatePhase phase, ReleaseInfo release, long totalBytes, long doneBytes,
            long elapsedMs, long checkedAt, long downloadedAt, String detail) {
        this.phase = phase;
        this.release = release;
        this.totalBytes = Math.max(0L, totalBytes);
        this.doneBytes = Math.max(0L, doneBytes);
        this.elapsedMs = Math.max(0L, elapsedMs);
        this.checkedAt = Math.max(0L, checkedAt);
        this.downloadedAt = Math.max(0L, downloadedAt);
        this.detail = detail == null ? "" : detail;
    }

    public static UpdateState initial() {
        return new UpdateState(UpdatePhase.IDLE, null, 0L, 0L, 0L, 0L, 0L, "");
    }

    /* ---------------- 状态迁移 ---------------- */

    public UpdateState toChecking() {
        return new UpdateState(UpdatePhase.CHECKING, release, 0L, 0L, 0L, checkedAt, 0L, "");
    }

    public UpdateState toLatest(String remoteVersion, long now) {
        return new UpdateState(UpdatePhase.LATEST, null, 0L, 0L, 0L, now, 0L,
                remoteVersion == null ? "" : remoteVersion);
    }

    public UpdateState toFound(ReleaseInfo info, long now) {
        long size = info == null ? 0L : info.apkSize;
        return new UpdateState(UpdatePhase.FOUND, info, size, 0L, 0L, now, 0L, "");
    }

    public UpdateState toFailed(String reason, long now) {
        /* 下载失败时保留 release，用户还能看到是哪个版本出的问题，并且能重新下载。 */
        return new UpdateState(UpdatePhase.FAILED, release, totalBytes, doneBytes, elapsedMs,
                checkedAt, 0L, reason);
    }

    public UpdateState withProgress(long done, long total, long elapsed) {
        return new UpdateState(UpdatePhase.DOWNLOADING, release, total, done, elapsed, checkedAt,
                0L, detail);
    }

    public UpdateState withRetry(int retry, int maximum, String reason) {
        return new UpdateState(UpdatePhase.DOWNLOADING, release, totalBytes, 0L, 0L, checkedAt,
                0L, "自动重试 " + retry + "/" + maximum);
    }

    public UpdateState toDownloading() {
        long size = release == null ? 0L : release.apkSize;
        return new UpdateState(UpdatePhase.DOWNLOADING, release, size, 0L, 0L, checkedAt, 0L, "");
    }

    public UpdateState toReady(long now) {
        long size = totalBytes > 0L ? totalBytes : (release == null ? 0L : release.apkSize);
        return new UpdateState(UpdatePhase.READY, release, size, size, elapsedMs, checkedAt, now, "");
    }

    /* ---------------- 展示用纯函数 ---------------- */

    /** 0-100 的整数百分比；总量未知时返回 0（界面按「准备中」显示）。 */
    public int percent() {
        long total = totalBytes > 0L ? totalBytes : (release == null ? 0L : release.apkSize);
        if (total <= 0L) return 0;
        long done = Math.min(doneBytes, total);
        return (int) (done * 100L / total);
    }

    /** 卡片的版本标题：「v0.4.1  ·  正式版」。 */
    public String versionLabel() {
        return release == null ? "" : release.versionLabel();
    }

    /** 「12.4 MB / 28.6 MB」。 */
    public String progressText() {
        long total = totalBytes > 0L ? totalBytes : (release == null ? 0L : release.apkSize);
        return (phase == UpdatePhase.DOWNLOADING && !detail.isEmpty() ? detail + " · " : "")
                + formatBytes(doneBytes) + " / " + formatBytes(total);
    }

    /** 「安装包 28.6 MB」。 */
    public String sizeText() {
        long total = totalBytes > 0L ? totalBytes : (release == null ? 0L : release.apkSize);
        return "安装包 " + formatBytes(total);
    }

    public String publishedText() {
        if (release == null || release.publishedDate.isEmpty()) return "";
        return release.publishedDate + " 发布";
    }

    /** 「较当前版本 +1 个版本」；远端不新时返回空串。 */
    public String diffText(String localVersion) {
        if (release == null) return "";
        int[] remote = GitHubUpdater.parse(release.version);
        int[] local = GitHubUpdater.parse(localVersion);
        if (remote == null || local == null) return "";
        int count = Math.max(remote.length, local.length);
        for (int i = 0; i < count; i++) {
            int left = i < remote.length ? remote[i] : 0;
            int right = i < local.length ? local[i] : 0;
            if (left != right) {
                int delta = left - right;
                return delta > 0 ? "较当前版本 +" + delta + " 个版本" : "";
            }
        }
        return "";
    }

    /** 「剩余约 2 分钟」；速度还测不出来时给「正在估算」。 */
    public String remainingText() {
        long total = totalBytes > 0L ? totalBytes : (release == null ? 0L : release.apkSize);
        long done = Math.min(doneBytes, total);
        if (total <= 0L) return "正在估算剩余时间";
        if (done >= total) return "即将完成";
        if (elapsedMs < 1500L || done <= 0L) return "正在估算剩余时间";
        double rate = (double) done / (double) elapsedMs;      /* byte/ms */
        long leftMs = (long) ((total - done) / Math.max(rate, 0.000001d));
        long leftSec = Math.max(1L, (leftMs + 999L) / 1000L);
        if (leftSec < 60L) return "剩余约 " + leftSec + " 秒";
        long minutes = (leftSec + 59L) / 60L;
        return "剩余约 " + minutes + " 分钟";
    }

    /** 1024 进制、一位小数；小于 1MB 用 KB，避免「0.0 MB」。 */
    public static String formatBytes(long bytes) {
        if (bytes <= 0L) return "0 MB";
        double kb = bytes / 1024d;
        if (kb < 1024d) return String.format(Locale.US, "%.0f KB", Math.max(1d, kb));
        double mb = kb / 1024d;
        if (mb < 1024d) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.1f GB", mb / 1024d);
    }
}
