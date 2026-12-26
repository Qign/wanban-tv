package tv.wanban.service.web;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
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

/**
 * 在线网页应用清单 {@code webapps.json} 的宿主拉取端（与 {@code AppLibrary} 同构）。
 *
 * <p>清单真源固定在应用仓库：{@value #MANIFEST_URL}。宿主不内置在线站点配置：
 * 启动先读上一次成功拉取的缓存（{@code files/market/webapps.json}），随后后台再拉一次，
 * 成功后原子写缓存并把新条目安装进大厅（{@link WebAppConfig#install}）。
 * 断网时只用上次缓存；首次启动且无网则只显示内置离线的 22 号。
 */
public final class WebAppLibrary {
    private static final String TAG = "WanbanWebApps";
    private static final String UA = "WanbanTV/0.5.0";
    private static final long MAX_BYTES = 512L * 1024L;
    public static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/Qign/wanban-apps/main/webapps.json";

    private static WebAppLibrary instance;

    public static synchronized WebAppLibrary load(Context context) {
        if (instance == null) instance = new WebAppLibrary(context);
        return instance;
    }

    public static WebAppLibrary get() { return instance; }

    private final Context context;
    private final File cacheFile;
    private final Handler main;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private volatile View target;
    private volatile String lastText = "";
    private volatile String lastRemoteText = "";
    private final java.util.concurrent.atomic.AtomicInteger dataVersion =
            new java.util.concurrent.atomic.AtomicInteger();

    private WebAppLibrary(Context context) {
        this.context = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        this.cacheFile = new File(new File(this.context.getFilesDir(), "market"), "webapps.json");
        this.main = new Handler(Looper.getMainLooper());
        /* 0.5.2.8：缓存读盘挪后台，首帧不等在线网页应用清单；22 号离线 H5 首帧即可玩。 */
        pool.execute(new Runnable() {
            @Override public void run() {
                final String cached = readText(cacheFile);
                if (cached != null) {
                    main.post(new Runnable() {
                        @Override public void run() { install(cached, true); }
                    });
                }
                refreshRemote();
            }
        });
    }

    public void setTarget(View view) { this.target = view; }

    public int dataVersion() { return dataVersion.get(); }

    private void refreshRemote() {
        pool.execute(new Runnable() {
            @Override public void run() {
                final String text = httpGetText(MANIFEST_URL);
                if (text == null || text.equals(lastText)) return;
                writeText(cacheFile, text);
                main.post(new Runnable() {
                    @Override public void run() { install(text, false); }
                });
            }
        });
    }

    /** 主线程解析并安装清单；任何坏条目只跳过自身，整份拒绝时保留旧缓存状态。 */
    private void install(String text, boolean fromCache) {
        if (text == null || text.trim().isEmpty() || text.equals(lastText)) return;
        if (fromCache && !lastRemoteText.isEmpty()) return;
        List<String> warnings = new ArrayList<String>();
        try {
            int installed = WebAppConfig.install(text, warnings);
            for (String warning : warnings) Log.w(TAG, "webapps: " + warning);
            lastText = text;
            if (!fromCache) lastRemoteText = text;
            dataVersion.incrementAndGet();
            Log.i(TAG, "webapps installed: " + installed);
            View view = target;
            if (view != null) view.postInvalidate();
        } catch (Exception error) {
            Log.e(TAG, "webapps rejected: " + error.getMessage());
        }
    }

    private String httpGetText(String url) {
        HttpURLConnection connection = null;
        InputStream in = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(12000);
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
                if (out.size() + got > MAX_BYTES) return null;
                out.write(buffer, 0, got);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.w(TAG, "webapps fetch failed: " + error);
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
