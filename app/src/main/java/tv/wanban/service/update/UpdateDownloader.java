package tv.wanban.service.update;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * v0.4.1：把 GitHub release 的 APK 下到应用私有目录。
 *
 * <p>几条硬口径（用户确认）：
 *
 * <ul>
 *   <li>只落到 {@code getFilesDir()/update/}，不碰外部存储，不需要额外存储权限。</li>
 *   <li>进程不退出就一直下；切 Tab、离开更新页只是界面没人看，线程照跑，进度留在
 *       {@link UpdateCenter} 里，回来接着显示。</li>
 *   <li>进程一退就断（本类不做跨进程续传），重进页面按「重新下载」处理。</li>
 *   <li>先写 .part，成功后再改名，避免半个包被当成可安装文件。</li>
 * </ul>
 */
public final class UpdateDownloader {
    public static final String DIR = "update";
    public static final String APK_NAME = "wanban-update.apk";
    private static final String PART_NAME = APK_NAME + ".part";
    private static final int TIMEOUT_MS = 30000;
    private static final int BUFFER = 16 * 1024;
    /** 进度回调最小间隔，避免每 16KB 就往主线程 post 一次。 */
    private static final long PROGRESS_STEP_MS = 200L;

    interface Progress {
        void onProgress(long done, long total, long elapsedMs);
        default void onRetry(int retry, int maximum, String reason) { }
    }

    private volatile boolean cancelled;
    private volatile boolean running;
    private volatile HttpURLConnection active;
    private boolean retryableFailure;
    static final int MAX_RETRIES = 5;
    interface Delay { void waitMs(long ms) throws InterruptedException; }
    private final Delay delay;
    interface Connections { HttpURLConnection open(String url) throws java.io.IOException; }
    private final Connections connections;
    public UpdateDownloader() { this(Thread::sleep); }
    UpdateDownloader(Delay delay) { this(delay,url -> (HttpURLConnection)new URL(url).openConnection()); }
    UpdateDownloader(Delay delay,Connections connections) { this.delay = delay; this.connections = connections; }
    private static final class DiskFailure extends java.io.IOException {
        DiskFailure(java.io.IOException cause) { super(cause); }
    }

    boolean running() {
        return running;
    }

    File apkFile(File filesDir) {
        return new File(new File(filesDir, DIR), APK_NAME);
    }

    File dir(File filesDir) {
        return new File(filesDir, DIR);
    }

    /** 上次进程被杀留下的半截包：进程退出即中断下载，下次启动清掉，页面给「重新下载」。 */
    void clearPartial(File filesDir) {
        File part = new File(dir(filesDir), PART_NAME);
        if (part.exists()) part.delete();
    }

    void cancel() {
        cancelled = true;
        HttpURLConnection connection = active;
        if (connection != null) connection.disconnect();
    }

    /**
     * 同步下载（调用方自己准备线程）。
     *
     * @return null 表示成功；否则是给人看的一句失败原因
     */
    String download(File filesDir, ReleaseInfo info, Progress progress) {
        cancelled = false;
        running = true;
        try {
            for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
                if (cancelled) return "下载已取消";
                retryableFailure = false;
                String result = downloadOnce(filesDir, info, progress);
                if (cancelled) return "下载已取消";
                if (result == null || !retryableFailure || attempt == MAX_RETRIES) return result;
                if (progress != null) progress.onRetry(attempt + 1, MAX_RETRIES, result);
                for (int step = 0; step < (attempt + 1) * 10 && !cancelled; step++) delay.waitMs(100);
            }
            return "下载失败，请重试";
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return "下载已中断";
        } finally {
            running = false;
            clearPartial(filesDir);
        }
    }

    // API 23-compatible preflight only; actual writes still report ENOSPC independently.
    @android.annotation.SuppressLint("UsableSpace")
    private String downloadOnce(File filesDir, ReleaseInfo info, Progress progress) {
        if (info == null || info.apkUrl == null || info.apkUrl.isEmpty()) return "没有可下载的安装包";
        File dir = dir(filesDir);
        if (!dir.exists() && !dir.mkdirs()) return "无法创建下载目录";
        File part = new File(dir, PART_NAME);
        File apk = new File(dir, APK_NAME);
        if (info.apkSize > 0 && dir.getUsableSpace() > 0 && dir.getUsableSpace() < info.apkSize)
            return "存储空间不足，请清理后重试";
        HttpURLConnection connection = null;
        FileOutputStream out = null;
        InputStream in = null;
        long started = System.currentTimeMillis();
        long lastNotify = 0L;
        try {
            if (apk.exists() && !apk.delete()) return "旧安装包占用中，请稍后重试";
            connection = connections.open(info.apkUrl);
            active = connection;
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", GitHubUpdater.USER_AGENT);
            connection.setRequestProperty("Accept-Encoding", "identity");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                retryableFailure = code == 408 || code == 429 || code >= 500;
                return "下载服务器响应异常（HTTP " + code + "）";
            }
            String contentType = connection.getContentType();
            if (contentType != null && contentType.toLowerCase(java.util.Locale.US).contains("text/html"))
                return "下载地址返回了网页，请稍后重试";
            long total = android.os.Build.VERSION.SDK_INT >= 24
                    ? connection.getContentLengthLong() : connection.getContentLength();
            long serverLength = total;
            if (info.apkSize > 0L) total = info.apkSize;
            if (serverLength > 0L && info.apkSize > 0L && serverLength != info.apkSize)
                throw new java.io.EOFException("APK size differs from release: " + serverLength);
            in = connection.getInputStream();
            try { out = new FileOutputStream(part); }
            catch (java.io.IOException error) { throw new DiskFailure(error); }
            if (progress != null) progress.onProgress(0L, total, 0L);
            byte[] buffer = new byte[BUFFER];
            long done = 0L;
            int got;
            while ((got = in.read(buffer)) != -1) {
                if (cancelled) break;
                try { out.write(buffer, 0, got); }
                catch (java.io.IOException error) { throw new DiskFailure(error); }
                done += got;
                if (total > 0L && done > total) throw new java.io.EOFException("APK exceeds declared size");
                long now = System.currentTimeMillis();
                if (progress != null && now - lastNotify >= PROGRESS_STEP_MS) {
                    lastNotify = now;
                    progress.onProgress(done, total, now - started);
                }
            }
            in.close();
            try { out.flush(); out.getFD().sync(); out.close(); }
            catch (java.io.IOException error) { throw new DiskFailure(error); }
            out = null;
            if (cancelled) {
                part.delete();
                return "下载已取消";
            }
            if (done == 0L || total > 0L && done != total || serverLength > 0L && done != serverLength)
                throw new java.io.EOFException("Incomplete APK: " + done + "/" + total);
            if (progress != null) progress.onProgress(done, total > 0L ? total : done,
                    System.currentTimeMillis() - started);
            if (part.renameTo(apk)) return null;
            /* 个别 ROM 上 rename 会失败，退化成复制后删除。 */
            if (!copy(part, apk)) { apk.delete(); return "安装包落盘失败，请检查存储空间"; }
            part.delete();
            return null;
        } catch (Exception error) {
            android.util.Log.w("WanbanUpdate", "APK download bytes=" + part.length()
                    + " expected=" + info.apkSize, error);
            retryableFailure = error instanceof java.io.IOException
                    && !(error instanceof DiskFailure) && !(error instanceof javax.net.ssl.SSLException);
            if (error instanceof DiskFailure) {
                String message = String.valueOf(error.getCause()).toLowerCase(java.util.Locale.US);
                return message.contains("enospc") || message.contains("space")
                        ? "存储空间不足，请清理后重试" : "安装包写入失败，请检查存储空间";
            }
            if (error instanceof java.net.SocketTimeoutException) return "连接或读取超时，请稍后重试";
            if (error instanceof java.net.UnknownHostException) return "无法解析下载地址，请检查网络";
            if (error instanceof javax.net.ssl.SSLException) return "安全连接失败，请检查设备时间和网络";
            if (error instanceof java.io.EOFException) return "安装包未下载完整，请重新下载";
            return "下载连接中断，请稍后重试";
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) { }
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (connection != null) connection.disconnect();
            active = null;
        }
    }

    private static boolean copy(File from, File to) {
        FileOutputStream out = null;
        InputStream in = null;
        try {
            in = new java.io.FileInputStream(from);
            out = new FileOutputStream(to);
            byte[] buffer = new byte[BUFFER];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            out.flush();
            return true;
        } catch (Exception error) {
            return false;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
        }
    }
}
