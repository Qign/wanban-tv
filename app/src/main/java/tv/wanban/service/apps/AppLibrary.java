package tv.wanban.service.apps;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.wanban.core.hall.GameCatalog;
import tv.wanban.core.hall.HallCardText;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;
import tv.wanban.service.market.AppIdRegistry;
import tv.wanban.service.market.MarketSources;
import tv.wanban.service.market.SourceIndex;

/**
 * C-01 §五 / E-07 §4: the mini-app market source.
 *
 * <p>Remote channel index ({@code index.json}) first, cached copy as fallback; each item
 * gets a persistent slot from {@link AppIdRegistry} and is registered as a hall
 * {@link GameMetadata} so it shows up in the market grid exactly like a ROM card.
 * Installing downloads the {@code .wba} (accelerated URL first, direct raw second),
 * hands it to {@link DexInstaller}, and {@link DexRuntime} loads what is on disk.
 */
public final class AppLibrary {
    private static final String TAG = "WanbanApps";
    private static final String UA = "WanbanTV/0.4.0.5";
    private static final long MAX_INDEX_BYTES = 1024 * 1024;
    private static final long MAX_DOWNLOAD_BYTES = 32L * 1024 * 1024;

    private static AppLibrary instance;

    public static synchronized AppLibrary load(Context context) {
        if (instance == null) instance = new AppLibrary(context);
        return instance;
    }

    public static AppLibrary get() { return instance; }

    private final Context context;
    private final File filesDir;
    private final File marketDir;
    private final File cacheFile;
    private final MarketSources.Source source;
    private final AppIdRegistry registry;
    private final Handler main;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    /** slot → index item. Written on the main thread only. */
    private final Map<Integer, SourceIndex.Item> entries = new LinkedHashMap<Integer, SourceIndex.Item>();
    private final Map<Integer, String> errors = new ConcurrentHashMap<Integer, String>();
    private final Map<Integer, Job> jobs = new ConcurrentHashMap<Integer, Job>();
    private volatile View target;
    private volatile String lastIndexText = "";

    private static final class Job {
        volatile boolean cancelled;
        volatile int percent;
        volatile long lastPost;
    }

    private AppLibrary(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.filesDir = this.context.getFilesDir();
        this.marketDir = new File(filesDir, "market");
        this.registry = AppIdRegistry.load(this.context);
        this.main = new Handler(Looper.getMainLooper());
        MarketSources sources = MarketSources.load(this.context);
        this.source = sources.appSource();
        this.cacheFile = source == null ? null : new File(marketDir, source.id + ".json");
        if (source == null) return;
        if (source.isAsset()) {
            String text = readAsset(source.assetPath());
            if (text != null) applyIndex(text);
        } else if (source.isRemote()) {
            String cached = readText(cacheFile);
            if (cached != null) applyIndex(cached);
            refreshRemote();
        }
    }

    public void setTarget(View view) { this.target = view; }

    public boolean isApp(int slot) { return AppIdRegistry.isAppSlot(slot); }

    public SourceIndex.Item item(int slot) { return entries.get(slot); }

    /** Slots of every item currently in the app source, in registry order. */
    public int[] entryIds() {
        int[] out = new int[entries.size()];
        int i = 0;
        for (Integer slot : entries.keySet()) out[i++] = slot;
        return out;
    }

    public int state(int slot) {
        SourceIndex.Item item = item(slot);
        if (item == null) return HallCardText.MISSING;
        if (jobs.containsKey(slot)) return HallCardText.DOWNLOADING;
        if (DexInstaller.isInstalled(filesDir, item.id, item.version)) return HallCardText.READY;
        return errors.containsKey(slot) ? HallCardText.FAILED : HallCardText.MISSING;
    }

    public int percent(int slot) {
        Job job = jobs.get(slot);
        return job == null ? 0 : job.percent;
    }

    public String error(int slot) {
        String text = errors.get(slot);
        return text == null ? "" : text;
    }

    public String cardText(int slot) {
        SourceIndex.Item item = item(slot);
        if (item == null) return "";
        int st = state(slot);
        if (st == HallCardText.DOWNLOADING) {
            return "安装中 " + Math.max(0, Math.min(99, percent(slot))) + "% · 返回键取消";
        }
        if (st == HallCardText.FAILED) {
            String message = error(slot);
            return HallCardText.trim(message.isEmpty() ? "安装失败" : message, 14) + " · OK 重试";
        }
        if (st == HallCardText.READY) {
            return "小应用 · v" + item.version + " · " + HallCardText.sizeHint(item.size) + " · 已安装";
        }
        return "小应用 · v" + item.version + " · " + HallCardText.sizeHint(item.size) + " · OK 安装";
    }

    /** true = ready to launch; false = install started (or already running / unavailable). */
    public boolean prepare(int slot) {
        SourceIndex.Item item = item(slot);
        if (item == null) return false;
        if (state(slot) == HallCardText.READY) return true;
        if (jobs.containsKey(slot)) return false;
        errors.remove(slot);
        Job job = new Job();
        jobs.put(slot, job);
        pool.execute(new Runnable() {
            @Override public void run() { runInstall(slot, item, job); }
        });
        refresh();
        return false;
    }

    public boolean cancel(int slot) {
        Job job = jobs.get(slot);
        if (job == null) return false;
        job.cancelled = true;
        refresh();
        return true;
    }

    public boolean remove(int slot) {
        SourceIndex.Item item = item(slot);
        if (item == null) return false;
        Job job = jobs.get(slot);
        if (job != null) job.cancelled = true;
        errors.remove(slot);
        boolean deleted = DexInstaller.deleteApp(filesDir, item.id);
        refresh();
        return deleted;
    }

    /* ---------------- install job (background thread) ---------------- */

    private void runInstall(final int slot, final SourceIndex.Item item, final Job job) {
        String error = null;
        File part = DexInstaller.partFile(filesDir, item.id);
        try {
            delete(part);
            File parent = part.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            boolean ok = false;
            IOException last = null;
            String[] urls = {item.url, item.urlFallback};
            for (int i = 0; i < urls.length && !ok; i++) {
                if (job.cancelled) break;
                if (i > 0 && urls[i].equals(urls[0])) break;
                if (urls[i].isEmpty()) continue;
                try {
                    download(urls[i], part, item.size, job);
                    ok = true;
                } catch (IOException failure) {
                    last = failure;
                    delete(part);
                }
            }
            if (job.cancelled) {
                error = null;
            } else if (!ok) {
                error = last == null || last.getMessage() == null ? "下载失败" : last.getMessage();
            } else {
                DexInstaller.install(part, item, filesDir);
                if (job.cancelled) DexInstaller.deleteApp(filesDir, item.id);
            }
        } catch (DexInstaller.InstallException failure) {
            error = describe(failure);
            Log.e(TAG, "install " + item.id + " rejected: " + failure.code + " " + failure.getMessage());
        } catch (Exception failure) {
            error = "安装失败";
            Log.e(TAG, "install " + item.id + " failed", failure);
        } finally {
            delete(part);
        }
        final String finalError = error;
        final boolean cancelled = job.cancelled;
        main.post(new Runnable() {
            @Override public void run() {
                jobs.remove(slot, job);
                if (finalError != null && !cancelled) errors.put(slot, finalError);
                refresh();
            }
        });
    }

    private void download(String url, File part, long expected, Job job) throws IOException {
        HttpURLConnection connection = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", UA);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) {
                throw new IOException("返回网页而非安装包");
            }
            long total = connection.getContentLength() > 0 ? connection.getContentLength() : expected;
            in = connection.getInputStream();
            out = new FileOutputStream(part);
            byte[] buffer = new byte[32768];
            long done = 0;
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (job.cancelled) throw new IOException("已取消");
                out.write(buffer, 0, got);
                done += got;
                if (done > MAX_DOWNLOAD_BYTES) throw new IOException("安装包过大");
                if (total > 0) {
                    int shown = (int) Math.min(99L, done * 100L / total);
                    if (shown != job.percent) {
                        job.percent = shown;
                        long now = SystemClock.uptimeMillis();
                        if (now - job.lastPost > 120) {
                            job.lastPost = now;
                            main.post(new Runnable() { @Override public void run() { refresh(); } });
                        }
                    }
                }
            }
            out.flush();
        } finally {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    static String describe(DexInstaller.InstallException failure) {
        String code = failure.code == null ? "" : failure.code;
        switch (code) {
            case "size-mismatch": return "安装包大小不符";
            case "sha-mismatch": return "安装包校验失败";
            case "bad-zip": return "安装包损坏";
            case "zip-slip": return "安装包含非法路径";
            case "zip-bomb": return "安装包超限";
            case "bad-content": return "安装包含禁止内容";
            case "bad-manifest": return "清单无效";
            case "bad-schema": return "清单版本不支持";
            case "bad-id": return "应用 ID 非法";
            case "bad-dex": return "dex 损坏";
            case "sdk-bundled": return "安装包误含 SDK 类";
            case "bad-entry": return "入口类缺失";
            default: return "安装失败";
        }
    }

    /* ---------------- index refresh ---------------- */

    private void refreshRemote() {
        final String url = source.manifest;
        pool.execute(new Runnable() {
            @Override public void run() {
                String text = httpGetText(url);
                if (text == null || text.equals(lastIndexText)) return;
                writeText(cacheFile, text);
                main.post(new Runnable() {
                    @Override public void run() { applyIndex(text); }
                });
            }
        });
    }

    /** Main thread. Registers new items; skips downgrades and incompatible SDK versions. */
    private void applyIndex(String text) {
        if (text == null || text.trim().isEmpty()) return;
        SourceIndex index;
        try {
            index = SourceIndex.parseSource(text, source.id);
        } catch (Exception error) {
            Log.e(TAG, "index rejected: " + error.getMessage());
            return;
        }
        for (String warning : index.warnings) Log.w(TAG, "index: " + warning);
        lastIndexText = text;
        Map<Integer, SourceIndex.Item> next = new LinkedHashMap<Integer, SourceIndex.Item>();
        for (SourceIndex.Item item : index.items) {
            if (item.apiVersion > SourceIndex.HOST_SDK_VERSION) continue;
            int slot = registry.slotOfApp(item.id);
            if (slot < 0) { Log.w(TAG, "no free slot for " + item.id); continue; }
            SourceIndex.Item old = entries.get(slot);
            if (old != null && compareVersion(old.version, item.version) > 0) continue;
            next.put(Integer.valueOf(slot), item);
            ensureMetadata(slot, item);
        }
        entries.clear();
        entries.putAll(next);
        GameCatalog.invalidate();
        refresh();
    }

    private void ensureMetadata(int slot, SourceIndex.Item item) {
        if (GameRegistry.get().find(slot) != null) return;
        int devices = GameMetadata.DEV_REMOTE | GameMetadata.DEV_KEYBOARD | GameMetadata.DEV_GAMEPAD;
        int required = GameMetadata.NEED_DPAD | GameMetadata.NEED_CONFIRM;
        int padButtons = GameMetadata.PAD_DPAD | GameMetadata.PAD_CONFIRM;
        String confirmLabel = "确认", secondLabel = "";
        InputSpec input = item.input;
        if (input != null) {
            if (input.pointer().needsPointer()) devices |= GameMetadata.DEV_MOUSE;
            int actions = 0, pads = 0;
            boolean moves = false, confirm = false, secondary = false, pause = false;
            for (String token : input.actions()) {
                if (InputActions.isMove(token)) moves = true;
                else if (InputActions.CONFIRM.equals(token)) confirm = true;
                else if (InputActions.SECONDARY.equals(token)) secondary = true;
                else if (InputActions.PAUSE.equals(token)) pause = true;
            }
            if (moves) { actions |= GameMetadata.NEED_DPAD; pads |= GameMetadata.PAD_DPAD; }
            if (confirm) { actions |= GameMetadata.NEED_CONFIRM; pads |= GameMetadata.PAD_CONFIRM; }
            if (secondary) { actions |= GameMetadata.NEED_SECOND_ACTION; pads |= GameMetadata.PAD_SECOND; }
            if (pause) pads |= GameMetadata.PAD_START;
            if (actions != 0) required = actions;
            if (pads != 0) padButtons = pads;
            Map<String, String> labels = input.labels();
            if (labels.containsKey(InputActions.CONFIRM)) confirmLabel = labels.get(InputActions.CONFIRM);
            if (labels.containsKey(InputActions.SECONDARY)) secondLabel = labels.get(InputActions.SECONDARY);
        }
        int layout = item.immersive() ? GameMetadata.LAYOUT_IMMERSIVE : GameMetadata.LAYOUT_CENTERED;
        GameMetadata.Pad pad = GameMetadata.pad(padButtons, confirmLabel, secondLabel,
                GameMetadata.SECOND_KEY_NONE, "");
        GameMetadata meta = new GameMetadata(slot, item.name, glyph(item.name), devices, layout,
                required, null, pad);
        InputSpec spec = input != null ? input : InputSpec.fromMetadata(meta);
        GameRegistry.get().register(meta, spec);
        Log.i(TAG, "registered app " + item.id + " at slot " + slot + " (" + item.version + ")");
    }

    private static String glyph(String name) {
        if (name == null || name.isEmpty()) return "应";
        return name.length() <= 2 ? name : name.substring(0, 1);
    }

    /** a.b.c compare; non-numeric parts count as 0. */
    static int compareVersion(String a, String b) {
        String[] left = (a == null ? "" : a).split("\\.");
        String[] right = (b == null ? "" : b).split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int l = part(left, i), r = part(right, i);
            if (l != r) return l < r ? -1 : 1;
        }
        return 0;
    }

    private static int part(String[] parts, int index) {
        if (index >= parts.length) return 0;
        try {
            return Integer.parseInt(parts[index].trim());
        } catch (NumberFormatException bad) {
            return 0;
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
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) return null;
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) return null;
            in = connection.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (out.size() + got > MAX_INDEX_BYTES) return null;
                out.write(buffer, 0, got);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.w(TAG, "index fetch failed: " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (connection != null) connection.disconnect();
        }
    }

    private String readAsset(String path) {
        InputStream in = null;
        try {
            in = context.getAssets().open(path);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int got;
            while ((got = in.read(buffer)) > 0) out.write(buffer, 0, got);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception error) {
            Log.e(TAG, "asset " + path + " unreadable: " + error);
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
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
            if (file.exists()) file.delete();
            if (!tmp.renameTo(file)) Log.w(TAG, "cache rename failed");
        } catch (IOException error) {
            Log.w(TAG, "cache write failed: " + error);
        }
    }

    private static void delete(File file) {
        if (file != null && file.exists()) //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    private void refresh() {
        View view = target;
        if (view != null) view.postInvalidate();
    }
}
