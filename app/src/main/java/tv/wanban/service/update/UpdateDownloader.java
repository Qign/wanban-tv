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
    private static final int TIMEOUT_MS = 15000;
    private static final int BUFFER = 16 * 1024;
    /** 进度回调最小间隔，避免每 16KB 就往主线程 post 一次。 */
    private static final long PROGRESS_STEP_MS = 200L;

    interface Progress {
        void onProgress(long done, long total, long elapsedMs);
    }

    private volatile boolean cancelled;
    private volatile boolean running;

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
    }

    /**
     * 同步下载（调用方自己准备线程）。
     *
     * @return null 表示成功；否则是给人看的一句失败原因
     */
    String download(File filesDir, ReleaseInfo info, Progress progress) {
        if (info == null || info.apkUrl == null || info.apkUrl.isEmpty()) return "没有可下载的安装包";
        File dir = dir(filesDir);
        if (!dir.exists() && !dir.mkdirs()) return "无法创建下载目录";
        File part = new File(dir, PART_NAME);
        File apk = new File(dir, APK_NAME);
        running = true;
        cancelled = false;
        HttpURLConnection connection = null;
        FileOutputStream out = null;
        long started = System.currentTimeMillis();
        long lastNotify = 0L;
        try {
            if (apk.exists() && !apk.delete()) return "旧安装包占用中，请稍后重试";
            connection = (HttpURLConnection) new URL(info.apkUrl).openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", GitHubUpdater.USER_AGENT);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return "下载地址不可用（HTTP "
                    + connection.getResponseCode() + "）";
            long total = android.os.Build.VERSION.SDK_INT >= 24
                    ? connection.getContentLengthLong() : connection.getContentLength();
            if (total <= 0L) total = info.apkSize;
            InputStream in = connection.getInputStream();
            out = new FileOutputStream(part);
            byte[] buffer = new byte[BUFFER];
            long done = 0L;
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (cancelled) break;
                out.write(buffer, 0, got);
                done += got;
                long now = System.currentTimeMillis();
                if (progress != null && now - lastNotify >= PROGRESS_STEP_MS) {
                    lastNotify = now;
                    progress.onProgress(done, total, now - started);
                }
            }
            in.close();
            out.flush();
            out.close();
            out = null;
            if (cancelled) {
                part.delete();
                return "下载已取消";
            }
            if (progress != null) progress.onProgress(done, total > 0L ? total : done,
                    System.currentTimeMillis() - started);
            if (part.renameTo(apk)) return null;
            /* 个别 ROM 上 rename 会失败，退化成复制后删除。 */
            if (!copy(part, apk)) return "安装包落盘失败";
            part.delete();
            return null;
        } catch (Exception error) {
            return "下载失败，请检查网络后重试";
        } finally {
            running = false;
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (connection != null) connection.disconnect();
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
