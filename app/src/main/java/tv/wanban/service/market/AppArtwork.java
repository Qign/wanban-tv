package tv.wanban.service.market;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 0.5.2.7 小应用图标 / 封面图加载器：内存 LruCache + files/market/art 磁盘缓存 + 后台拉取。
 *
 * <p>渲染线程只读内存或本地磁盘（带采样压缩），未命中时触发后台 HTTP 下载（加速地址失败回退直连），
 * 下完后回调主线程刷新界面。下载失败进入 30 秒冷却，避免每帧重复打网络请求。
 */
public final class AppArtwork {
    private static final long FAIL_RETRY_MS = 30_000L;
    private static final long MAX_BYTES = 8L * 1024L * 1024L;
    private static final String UA = "WanbanTV-Artwork/1.0";

    private final File dir;
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(32 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Long> failedAt = new ConcurrentHashMap<String, Long>();
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Runnable onImageReady;

    public AppArtwork(Context context) {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        this.dir = new File(app.getFilesDir(), "market/art");
        //noinspection ResultOfMethodCallIgnored
        this.dir.mkdirs();
    }

    public void setOnImageReady(Runnable onImageReady) { this.onImageReady = onImageReady; }

    /**
     * 同步返回已就绪位图；尚未就绪时触发后台下载并返回 null（调用方先画回退色块，下完自动刷新）。
     * @param maxDim 解码最长边目标像素（图标 256、封面 1024）
     */
    public Bitmap bitmap(String url, String fallbackUrl, int maxDim) {
        if (url == null || url.isEmpty()) return null;
        File file = fileFor(url);
        String memKey = file.getAbsolutePath() + "@" + maxDim;
        Bitmap cached = memory.get(memKey);
        if (cached != null && !cached.isRecycled()) return cached;

        if (file.isFile()) {
            Bitmap decoded = decodeSampled(file, maxDim);
            if (decoded != null) {
                memory.put(memKey, decoded);
                return decoded;
            }
            // 半截或损坏的缓存文件清掉，触发重新拉取
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        enqueue(url, fallbackUrl, file, memKey, maxDim);
        return null;
    }

    private void enqueue(String url, String fallbackUrl, File file, String memKey, int maxDim) {
        String flightKey = file.getAbsolutePath() + "@" + maxDim;
        if (!inFlight.add(flightKey)) return;
        Long lastFail = failedAt.get(flightKey);
        long now = System.currentTimeMillis();
        if (lastFail != null && now - lastFail.longValue() < FAIL_RETRY_MS) {
            inFlight.remove(flightKey);
            return;
        }
        pool.execute(new Runnable() {
            @Override public void run() {
                boolean ok = download(url, file);
                if (!ok && fallbackUrl != null && !fallbackUrl.isEmpty() && !fallbackUrl.equals(url)) {
                    ok = download(fallbackUrl, file);
                }
                inFlight.remove(flightKey);
                if (ok) {
                    failedAt.remove(flightKey);
                    // 后台预解码放进内存缓存，主线程下一帧直接可用
                    Bitmap bmp = decodeSampled(file, maxDim);
                    if (bmp != null) memory.put(memKey, bmp);
                    Runnable cb = onImageReady;
                    if (cb != null) main.post(cb);
                } else {
                    failedAt.put(flightKey, System.currentTimeMillis());
                }
            }
        });
    }

    private boolean download(String url, File target) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return false;
            String type = conn.getContentType();
            if (type != null && type.toLowerCase(java.util.Locale.US).contains("text/html")) return false;
            in = conn.getInputStream();
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) return false;
                out.write(buf, 0, n);
            }
            out.flush();
            out.close();
            out = null;
            if (tmp.length() <= 0) return false;
            if (target.isFile() && !target.delete()) return false;
            return tmp.renameTo(target);
        } catch (Exception e) {
            return false;
        } finally {
            if (out != null) try { out.close(); } catch (Exception ignored) { }
            if (in != null) try { in.close(); } catch (Exception ignored) { }
            if (conn != null) conn.disconnect();
            if (tmp.isFile()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static Bitmap decodeSampled(File file, int maxDim) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            int sample = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while (longest / sample > maxDim * 1.5f) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Exception e) {
            return null;
        }
    }

    private File fileFor(String url) {
        String name = hex(md5(url.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return new File(dir, name + ".img");
    }

    private static byte[] md5(byte[] data) {
        try {
            return MessageDigest.getInstance("MD5").digest(data);
        } catch (Exception e) {
            return data;
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }
}
