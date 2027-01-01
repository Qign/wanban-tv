package tv.wanban.service.rom;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tv.wanban.service.market.ContentTasks;
import tv.wanban.service.market.AtomicText;

/**
 * A5.2: two-thread ROM downloader with a single in-flight task per game.
 *
 * <p>Every task tries the accelerated URL first and the direct raw URL second, so a
 * dead gh-proxy degrades instead of failing the card. Progress is reported per game
 * (0..99 while writing, 100 once renamed) and cancelling leaves no .part behind.
 */
final class RomDownloader {
    interface Watch {
        void changed();
        void failed(String gameId, String error);
    }

    private static final int CONNECT_TIMEOUT = 12000;
    private static final int READ_TIMEOUT = 20000;
    private static final long MIN_BYTES = 1024L;

    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final Set<String> running = Collections.synchronizedSet(new HashSet<String>());
    private final Set<String> cancelled = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, Integer> percent = Collections.synchronizedMap(new HashMap<String, Integer>());
    private volatile String lastError = "";

    boolean isRunning(String gameId) { return running.contains(gameId); }

    int percent(String gameId) {
        Integer value = percent.get(gameId);
        return value == null ? 0 : value;
    }

    boolean busy() { return !running.isEmpty(); }

    String lastError() { return lastError; }

    void cancel(String gameId) {
        if (!running.contains(gameId)) return;
        cancelled.add(gameId);
    }

    /** Starts {@code gameId}; a second call while it is in flight is ignored. */
    void start(final String gameId, final String primary, final String fallback, final File target,
               final long expected, final Watch watch) {
        start(gameId, primary, fallback, target, expected, "", watch);
    }

    void start(final String gameId, final String primary, final String fallback, final File target,
               final long expected, final String expectedHash, final Watch watch) {
        if (!running.add(gameId)) return;
        cancelled.remove(gameId);
        percent.put(gameId, 0);
        pool.execute(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                String error = null;
                try {
                    String[] urls = {primary, fallback};
                    for (int attempt = 0; attempt < urls.length && !ok; attempt++) {
                        String url = urls[attempt];
                        if (url == null || url.isEmpty()) continue;
                        if (attempt > 0 && url.equals(primary)) break;
                        if (cancelled.contains(gameId)) { error = "已取消"; break; }
                        try {
                            ContentTasks.shared.update(gameId,ContentTasks.DOWNLOADING,0,"");
                            transfer(gameId, url, target, expected, expectedHash);
                            ok = true;
                        } catch (IOException failure) {
                            error = failure.getMessage() == null
                                    ? failure.getClass().getSimpleName() : failure.getMessage();
                        }
                        watch.changed();
                    }
                } finally {
                    running.remove(gameId);
                    ContentTasks.shared.update(gameId, cancelled.contains(gameId) ? ContentTasks.CANCELLED : ok ? ContentTasks.READY : ContentTasks.FAILED,
                            ok ? 100 : 0, error);
                    cancelled.remove(gameId);
                    if (!ok) percent.remove(gameId);
                    watch.changed();
                    if (!ok) {
                        lastError = error == null ? "" : error;
                        watch.failed(gameId, lastError);
                    }
                }
            }
        });
    }

    private void transfer(String gameId, String url, File target, long expected, String expectedHash) throws IOException {
        File dir = target.getParentFile();
        if (dir != null && !dir.exists()) dir.mkdirs();
        File part = RomStore.part(target);
        if (part.exists() && !part.delete()) throw new IOException("旧临时文件占用");
        HttpURLConnection connection = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT);
            connection.setReadTimeout(READ_TIMEOUT);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "WanbanTV/0.2.4");
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html"))
                throw new IOException("返回网页而非 ROM");
            long total = connection.getContentLength() > 0 ? connection.getContentLength() : expected;
            in = connection.getInputStream();
            out = new FileOutputStream(part);
            byte[] buffer = new byte[32768];
            long done = 0;
            int got;
            int lastShown = -1;
            while ((got = in.read(buffer)) > 0) {
                if (cancelled.contains(gameId)) throw new IOException("已取消");
                out.write(buffer, 0, got);
                done += got;
                int shown = total > 0 ? (int) Math.min(99L, done * 100L / total) : 50;
                if (shown != lastShown) { lastShown = shown; percent.put(gameId, shown); ContentTasks.shared.update(gameId,ContentTasks.DOWNLOADING,shown,""); }
            }
            out.flush();
            out.close();
            out = null;
            if (done < MIN_BYTES) throw new IOException("文件过小 " + done + "B");
            if (cancelled.contains(gameId)) throw new IOException("已取消");
            ContentTasks.shared.update(gameId,ContentTasks.VERIFYING,100,"");
            if (!RomStore.verified(part, expected, expectedHash)) throw new IOException("文件大小或校验值不符");
            // Android rename replaces the old file atomically; a failed rename preserves it.
            if (!AtomicText.replace(part, target)) throw new IOException("落盘失败");
            percent.put(gameId, 100);
        } finally {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
            if (part.exists()) part.delete();
        }
    }
}
