package tv.wanban.service.plugin;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import tv.wanban.core.input.PadLayout;
import tv.wanban.service.market.MiniJson;

/**
 * 插件中心（v0.5.2 手机手柄 H5 页面；v0.5.2.2 增虚拟手柄布局参数包 {@code pad-layout}）。
 * {@code core} 只在清单里预留。
 *
 * <p>存储（应用私有目录，只读语义，不落外部存储）：
 * <pre>
 * files/plugins/plugins.json              最近一次成功拉取的清单缓存
 * files/plugins/pad-h5/active.json        当前生效版本记录 {version, sha256, installedAt}
 * files/plugins/pad-h5/&lt;version&gt;/handheld.html   解压后的页面文件
 * </pre>
 *
 * <p>回退链：插件页（读不到 / 校验不过 / 被停用）→ 内置 {@code assets/www/handheld.html}。
 * 下载永远是「先写 .part → 校验大小与 sha256 → 再改名生效」，失败保留旧版本。
 *
 * <p>版本规则与小应用在线更新一致：只升不降；内置页按
 * {@link PluginIndex#BUILTIN_PAD_VERSION} 参与比较，所以 0.5.2 首发时不会让用户
 * 白下一份和内置完全相同的 1.0.0。
 */
public final class PluginCenter {
    public interface Listener {
        void onPluginState();
    }

    private static final String TAG = "WanbanPlugin";
    /** 清单地址固定指向分发仓库；文件下载地址由清单里的 repo/base/proxy 推导。 */
    private static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/Qign/wanban-apps/main/plugins.json";
    private static final String PROXY_PREFIX = "https://gh-proxy.org/";
    private static final String UA = "WanbanTV/0.5.2";
    private static final String KIND = PluginIndex.KIND_PAD_H5;
    private static final String KIND_LAYOUT = PluginIndex.KIND_PAD_LAYOUT;
    private static final String PAD_DIR = "pad-h5";
    private static final String PAD_ENTRY = "handheld.html";
    private static final String LAYOUT_DIR = "pad-layout";
    private static final String LAYOUT_ENTRY = "layout.json";
    private static final String LAYOUT_ACTIVE = "active-layout.json";
    private static final String ACTIVE_FILE = "active.json";
    private static final long MAX_MANIFEST_BYTES = 512L * 1024L;
    private static final long MAX_PLUGIN_BYTES = 4L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 20000;

    private static PluginCenter instance;

    /** 应用启动时调用一次（大厅构造里）；重复调用返回同一实例。 */
    public static synchronized PluginCenter load(Context context) {
        if (instance == null) instance = new PluginCenter(context.getApplicationContext());
        return instance;
    }

    /** 可能为 null（未初始化时），调用方需兜底回退内置页。 */
    public static PluginCenter get() { return instance; }

    private final Context context;
    private final File root;
    private final File manifestCache;
    private final File padRoot;
    private final File layoutRoot;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<Listener>();

    private volatile PluginIndex index;
    private volatile String currentVersion = "";
    private volatile String currentSha = "";
    private volatile boolean checking;
    private volatile boolean downloading;
    private volatile int percent;
    private volatile String lastError = "";
    /** 最近一次检查结果：updated / latest / ""（未产生结果）。供设置页给一次性提示。 */
    private volatile String lastResult = "";
    /* v0.5.2.2：pad-layout 布局参数包（独立于手柄页的状态） */
    private volatile String layoutVersion = "";
    private volatile String layoutSha = "";
    private volatile boolean layoutChecking;
    private volatile boolean layoutDownloading;
    private volatile int layoutPercent;
    private volatile String layoutError = "";
    private volatile String layoutResult = "";

    private PluginCenter(Context context) {
        this.context = context;
        this.root = new File(context.getFilesDir(), "plugins");
        this.manifestCache = new File(root, "plugins.json");
        this.padRoot = new File(root, PAD_DIR);
        this.layoutRoot = new File(root, LAYOUT_DIR);
        loadActive();
        loadActiveLayout();
        loadCachedManifest();
        refreshManifestSilently();
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) listeners.add(listener);
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /* ---------------- 对外状态（全部可在任意线程读） ---------------- */

    /** 当前生效的插件版本；空串 = 内置页。 */
    public String currentVersion() { return hasPlugin()?currentVersion:""; }

    public boolean hasPlugin() { return currentVersion != null && !currentVersion.isEmpty() && !PluginIndex.newer(PluginIndex.BUILTIN_PAD_VERSION,currentVersion); }

    public String latestVersion() {
        PluginIndex.Item item = latestPad();
        return item == null ? "" : item.version;
    }

    public boolean isChecking() { return checking; }

    public boolean isDownloading() { return downloading; }

    public int percent() { return percent; }

    public boolean isBusy() { return checking || downloading || layoutChecking || layoutDownloading; }

    public String lastError() { return lastError == null ? "" : lastError; }

    public String lastResult() { return lastResult == null ? "" : lastResult; }

    /** 是否已有比当前（含内置 1.0.0）更新的手柄页可装。 */
    public boolean updateAvailable() {
        PluginIndex.Item item = latestPad();
        if (item == null) return false;
        return PluginIndex.newer(item.version, effectiveVersion());
    }

    /** 供界面比较用：装了插件取插件版本，否则取内置版本。 */
    public String effectiveVersion() {
        return hasPlugin() ? currentVersion : PluginIndex.BUILTIN_PAD_VERSION;
    }

    private PluginIndex.Item latestPad() {
        PluginIndex snapshot = index;
        if (snapshot == null) return null;
        return PluginIndex.latest(KIND, snapshot.items, PluginIndex.HOST_API);
    }

    /* ---------------- v0.5.2.2：pad-layout 布局参数包 ---------------- */

    /** 当前生效的布局包版本；空串 = 宿主内置布局。 */
    public String layoutVersion() { return layoutVersion == null ? "" : layoutVersion; }

    public boolean hasLayout() { return layoutVersion != null && !layoutVersion.isEmpty(); }

    public String layoutLatestVersion() {
        PluginIndex.Item item = latestLayout();
        return item == null ? "" : item.version;
    }

    public boolean layoutIsChecking() { return layoutChecking; }

    public boolean layoutIsDownloading() { return layoutDownloading; }

    public int layoutPercent() { return layoutPercent; }

    public String layoutError() { return layoutError == null ? "" : layoutError; }

    public String layoutResult() { return layoutResult == null ? "" : layoutResult; }

    /** 供界面比较用：装了布局包取包版本，否则空串（内置布局不参与版本比较）。 */
    public String layoutEffectiveVersion() {
        return hasLayout() ? layoutVersion : PluginIndex.BUILTIN_LAYOUT_VERSION;
    }

    public boolean layoutUpdateAvailable() {
        PluginIndex.Item item = latestLayout();
        if (item == null) return false;
        return PluginIndex.newer(item.version, layoutEffectiveVersion());
    }

    private PluginIndex.Item latestLayout() {
        PluginIndex snapshot = index;
        if (snapshot == null) return null;
        return PluginIndex.latest(KIND_LAYOUT, snapshot.items, PluginIndex.HOST_API);
    }

    /** 检查并安装布局包：拉清单 → 有更新就下载、校验、激活；没有就记 latest。 */
    public boolean checkAndInstallLayout() {
        if (isBusy()) return false;
        layoutChecking = true;
        layoutError = "";
        layoutResult = "";
        notifyChanged();
        pool.execute(new Runnable() {
            @Override public void run() { runCheckAndInstallLayout(); }
        });
        return true;
    }

    /** 恢复内置布局：清掉布局包生效记录与目录。 */
    public boolean restoreBuiltinLayout() {
        if (isBusy()) return false;
        layoutVersion = "";
        layoutSha = "";
        layoutError = "";
        layoutResult = "";
        delete(new File(layoutRoot, LAYOUT_ACTIVE));
        deleteTree(layoutRoot);
        notifyChanged();
        return true;
    }

    /**
     * 取当前生效的布局包；未装 / 文件丢失 / sha 不符 / JSON 解析失败一律返回 null，
     * 调用方自动回落宿主内置布局。
     */
    public PadLayout activeLayout() {
        String version = layoutVersion;
        if (version == null || version.isEmpty()) return null;
        File file = new File(new File(layoutRoot, version), LAYOUT_ENTRY);
        if (!file.isFile()) return null;
        byte[] data = readBytes(file, MAX_PLUGIN_BYTES);
        if (data == null || data.length == 0) return null;
        String expect = layoutSha;
        if (expect != null && !expect.isEmpty() && !sha256(data).equalsIgnoreCase(expect)) {
            Log.w(TAG, "active layout sha mismatch, falling back to builtin");
            return null;
        }
        return PadLayoutParser.parse(new String(data, StandardCharsets.UTF_8));
    }

    /* ---------------- 动作 ---------------- */

    /**
     * 检查并安装：拉清单 → 有比当前新的手柄页就下载、校验、切换；没有就记 latest。
     * 同步返回 false 表示已有任务在跑。
     */
    public boolean checkAndInstall() {
        if (isBusy()) return false;
        checking = true;
        lastError = "";
        lastResult = "";
        notifyChanged();
        pool.execute(new Runnable() {
            @Override public void run() { runCheckAndInstall(); }
        });
        return true;
    }

    /** 恢复内置：清掉生效记录与 pad 插件目录；下载中不允许操作。 */
    public boolean restoreBuiltin() {
        if (isBusy()) return false;
        currentVersion = "";
        currentSha = "";
        lastError = "";
        lastResult = "";
        delete(new File(padRoot, ACTIVE_FILE));
        deleteTree(padRoot);
        notifyChanged();
        return true;
    }

    /**
     * 取当前生效的手柄页字节；没有插件、文件丢失或校验不过一律返回 null，
     * 由调用方回退内置 assets。
     */
    public byte[] activePadPage() {
        String version = currentVersion();
        if (version == null || version.isEmpty()) return null;
        File file = new File(new File(padRoot, version), PAD_ENTRY);
        if (!file.isFile()) return null;
        byte[] data = readBytes(file, MAX_PLUGIN_BYTES);
        if (data == null || data.length == 0) return null;
        String expect = currentSha;
        if (expect != null && !expect.isEmpty() && !sha256(data).equalsIgnoreCase(expect)) {
            Log.w(TAG, "active pad page sha mismatch, falling back to builtin");
            return null;
        }
        return data;
    }

    /* ---------------- 后台任务 ---------------- */

    private void runCheckAndInstall() {
        String text = fetchText(MANIFEST_URL);
        if (text == null || text.trim().isEmpty()) {
            text = fetchText(PROXY_PREFIX + MANIFEST_URL);
        }
        if (text == null || text.trim().isEmpty()) {
            finishWithError("网络不可用");
            return;
        }
        PluginIndex parsed;
        try {
            parsed = PluginIndex.parseForCache(text);
        } catch (Exception bad) {
            Log.w(TAG, "manifest rejected: " + bad.getMessage());
            finishWithError("清单无效");
            return;
        }
        for (String warning : parsed.warnings) Log.w(TAG, "manifest: " + warning);
        tv.wanban.service.market.AtomicText.write(manifestCache, text);
        index = parsed;
        PluginIndex.Item item = PluginIndex.latest(KIND, parsed.items, PluginIndex.HOST_API);
        if (item == null) {
            finishWithError("清单里没有手柄页");
            return;
        }
        if (!PluginIndex.newer(item.version, effectiveVersion())) {
            checking = false;
            lastResult = "latest";
            notifyChanged();
            return;
        }
        checking = false;
        downloading = true;
        percent = 0;
        notifyChanged();

        String failure = "";
        boolean installed = false;
        File part = new File(padRoot, ".part-" + item.version);
        try {
            ensureDir(padRoot);
            delete(part);
            String[] urls = {item.url, item.urlFallback};
            boolean got = false;
            for (int i = 0; i < urls.length && !got; i++) {
                String url = urls[i];
                if (url == null || url.isEmpty()) continue;
                if (i > 0 && url.equals(urls[0])) break;
                try {
                    delete(part);
                    download(url, part, item.size);
                    got = true;
                } catch (IOException failureOfUrl) {
                    failure = failureOfUrl.getMessage() == null
                            ? "下载失败" : failureOfUrl.getMessage();
                }
            }
            if (!got) {
                throw new IOException(failure.isEmpty() ? "下载失败" : failure);
            }
            if (part.length() != item.size) throw new IOException("大小不符");
            String sha = sha256(part);
            if (!sha.equalsIgnoreCase(item.sha256)) throw new IOException("校验失败");

            File destDir = new File(padRoot, item.version);
            ensureDir(destDir);
            File dest = new File(destDir, PAD_ENTRY);
            delete(dest);
            if (!part.renameTo(dest)) throw new IOException("写入失败");
            writeActive(item, sha);
            currentVersion = item.version;
            currentSha = sha;
            installed = true;
            prunePadVersions(item.version);
            lastResult = "updated";
            lastError = "";
            Log.i(TAG, "pad-h5 installed " + item.version);
        } catch (IOException failureOfInstall) {
            String message = failureOfInstall.getMessage() == null
                    ? "更新失败" : failureOfInstall.getMessage();
            lastError = message;
            Log.w(TAG, "pad-h5 install failed: " + message);
        } finally {
            delete(part);
            checking = false;
            downloading = false;
            if (!installed && lastError.isEmpty()) lastError = "更新失败";
            notifyChanged();
        }
    }

    /** v0.5.2.2：pad-layout 的检查、下载、校验、激活（结构与手柄页一致，独立状态字段）。 */
    private void runCheckAndInstallLayout() {
        String text = fetchText(MANIFEST_URL);
        if (text == null || text.trim().isEmpty()) {
            text = fetchText(PROXY_PREFIX + MANIFEST_URL);
        }
        if (text == null || text.trim().isEmpty()) {
            finishLayoutWithError("网络不可用");
            return;
        }
        PluginIndex parsed;
        try {
            parsed = PluginIndex.parseForCache(text);
        } catch (Exception bad) {
            Log.w(TAG, "manifest rejected: " + bad.getMessage());
            finishLayoutWithError("清单无效");
            return;
        }
        for (String warning : parsed.warnings) Log.w(TAG, "manifest: " + warning);
        tv.wanban.service.market.AtomicText.write(manifestCache, text);
        index = parsed;
        PluginIndex.Item item = PluginIndex.latest(KIND_LAYOUT, parsed.items, PluginIndex.HOST_API);
        if (item == null) {
            finishLayoutWithError("清单里没有布局包");
            return;
        }
        if (!PluginIndex.newer(item.version, layoutEffectiveVersion())) {
            layoutChecking = false;
            layoutResult = "latest";
            notifyChanged();
            return;
        }
        layoutChecking = false;
        layoutDownloading = true;
        layoutPercent = 0;
        notifyChanged();

        String failure = "";
        boolean installed = false;
        File part = new File(layoutRoot, ".part-" + item.version);
        try {
            ensureDir(layoutRoot);
            delete(part);
            String[] urls = {item.url, item.urlFallback};
            boolean got = false;
            for (int i = 0; i < urls.length && !got; i++) {
                String url = urls[i];
                if (url == null || url.isEmpty()) continue;
                if (i > 0 && url.equals(urls[0])) break;
                try {
                    delete(part);
                    download(url, part, item.size, true);
                    got = true;
                } catch (IOException failureOfUrl) {
                    failure = failureOfUrl.getMessage() == null
                            ? "下载失败" : failureOfUrl.getMessage();
                }
            }
            if (!got) throw new IOException(failure.isEmpty() ? "下载失败" : failure);
            if (part.length() != item.size) throw new IOException("大小不符");
            String sha = sha256(part);
            if (!sha.equalsIgnoreCase(item.sha256)) throw new IOException("校验失败");
            byte[] data = readBytes(part, MAX_PLUGIN_BYTES);
            PadLayout check = data == null ? null
                    : PadLayoutParser.parse(new String(data, StandardCharsets.UTF_8));
            if (check == null || check.isEmpty()) throw new IOException("布局无效");

            File destDir = new File(layoutRoot, item.version);
            ensureDir(destDir);
            File dest = new File(destDir, LAYOUT_ENTRY);
            delete(dest);
            if (!part.renameTo(dest)) throw new IOException("写入失败");
            writeActiveLayout(item, sha);
            layoutVersion = item.version;
            layoutSha = sha;
            installed = true;
            pruneLayoutVersions(item.version);
            layoutResult = "updated";
            layoutError = "";
            Log.i(TAG, "pad-layout installed " + item.version);
        } catch (IOException failureOfInstall) {
            String message = failureOfInstall.getMessage() == null
                    ? "更新失败" : failureOfInstall.getMessage();
            layoutError = message;
            Log.w(TAG, "pad-layout install failed: " + message);
        } finally {
            delete(part);
            layoutChecking = false;
            layoutDownloading = false;
            if (!installed && layoutError.isEmpty()) layoutError = "更新失败";
            notifyChanged();
        }
    }

    private void finishLayoutWithError(String message) {
        layoutChecking = false;
        layoutDownloading = false;
        layoutError = message;
        layoutResult = "";
        notifyChanged();
    }

    private void finishWithError(String message) {
        checking = false;
        downloading = false;
        lastError = message;
        lastResult = "";
        notifyChanged();
    }

    private volatile String checkSummary="尚未检查";
    public String checkSummary(){return checkSummary;}
    public void checkAvailable() {
        if(isBusy())return;
        checking=true;checkSummary="检查中…";notifyChanged();
        pool.execute(()->{
            try {
                String text=fetchText(MANIFEST_URL);
                if(text==null||text.trim().isEmpty())text=fetchText(PROXY_PREFIX+MANIFEST_URL);
                if(text==null||text.trim().isEmpty())throw new IOException("网络不可用");
                PluginIndex parsed=PluginIndex.parseForCache(text);
                tv.wanban.service.market.AtomicText.write(manifestCache,text);index=parsed;
                if(latestPad()==null||latestLayout()==null)throw new IOException("清单缺少手柄或布局");
                checkSummary="手机手柄："+(updateAvailable()?"可更新 v"+latestVersion():"已是最新")
                    +" · 虚拟按键布局："+(layoutUpdateAvailable()?"可更新 v"+layoutLatestVersion():"已是最新");
            }catch(Exception e){checkSummary="手柄与布局检查失败，请重试";}
            finally{checking=false;notifyChanged();}
        });
    }
    /** 启动时静默刷新清单缓存：只更新可用版本信息，不自动下载。 */
    private void refreshManifestSilently() {
        pool.execute(new Runnable() {
            @Override public void run() {
                String text = fetchText(MANIFEST_URL);
                if (text == null || text.trim().isEmpty()) {
                    text = fetchText(PROXY_PREFIX + MANIFEST_URL);
                }
                if (text == null || text.trim().isEmpty()) return;
                try {
                    PluginIndex parsed = PluginIndex.parseForCache(text);
                    tv.wanban.service.market.AtomicText.write(manifestCache, text);
                    index = parsed;
                    notifyChanged();
                } catch (Exception ignored) {
                    /* 坏清单不覆盖旧缓存；用户手动检查时会再报错 */
                }
            }
        });
    }

    /* ---------------- 落盘 ---------------- */

    private void loadActive() {
        String text = readText(new File(padRoot, ACTIVE_FILE));
        if (text == null) return;
        try {
            Map<String, Object> root = MiniJson.parseObject(text);
            String version = MiniJson.str(root, "version", "");
            String sha = MiniJson.str(root, "sha256", "");
            if (version.isEmpty()) return;
            File page = new File(new File(padRoot, version), PAD_ENTRY);
            if (!page.isFile() || page.length() <= 0) return;
            currentVersion = version;
            currentSha = sha;
        } catch (Exception ignored) {
            /* active.json 坏了就当没装，回退内置页 */
        }
    }

    private void loadActiveLayout() {
        String text = readText(new File(layoutRoot, LAYOUT_ACTIVE));
        if (text == null) return;
        try {
            Map<String, Object> root = MiniJson.parseObject(text);
            String version = MiniJson.str(root, "version", "");
            String sha = MiniJson.str(root, "sha256", "");
            if (version.isEmpty()) return;
            File file = new File(new File(layoutRoot, version), LAYOUT_ENTRY);
            if (!file.isFile() || file.length() <= 0) return;
            layoutVersion = version;
            layoutSha = sha;
        } catch (Exception ignored) {
            /* active-layout.json 坏了就当没装，回退内置布局 */
        }
    }

    private void writeActiveLayout(PluginIndex.Item item, String sha) {
        String json = "{\"version\":\"" + item.version + "\",\"id\":\"" + item.id
                + "\",\"sha256\":\"" + sha + "\",\"installedAt\":" + System.currentTimeMillis() + "}";
        writeText(new File(layoutRoot, LAYOUT_ACTIVE), json);
    }

    private void pruneLayoutVersions(String keep) {
        File[] dirs = layoutRoot.listFiles();
        if (dirs == null) return;
        for (File dir : dirs) {
            if (!dir.isDirectory() || keep.equals(dir.getName())) continue;
            deleteTree(dir);
        }
    }

    private void loadCachedManifest() {
        String text = readText(manifestCache);
        if (text == null) return;
        try {
            index = PluginIndex.parseForCache(text);
        } catch (Exception ignored) {
            /* 缓存清单坏了只当没有，不影响启动 */
        }
    }

    private void writeActive(PluginIndex.Item item, String sha) {
        String json = "{\"version\":\"" + item.version + "\",\"id\":\"" + item.id
                + "\",\"sha256\":\"" + sha + "\",\"installedAt\":" + System.currentTimeMillis() + "}";
        writeText(new File(padRoot, ACTIVE_FILE), json);
    }

    /** 只留当前版本，旧版本目录清掉（内置页永远是最后兜底，不需要保留旧插件）。 */
    private void prunePadVersions(String keep) {
        File[] dirs = padRoot.listFiles();
        if (dirs == null) return;
        for (File dir : dirs) {
            if (!dir.isDirectory()) continue;
            if (keep.equals(dir.getName())) continue;
            deleteTree(dir);
        }
    }

    /* ---------------- 网络 ---------------- */

    private String fetchText(String url) {
        HttpURLConnection connection = null;
        InputStream in = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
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
                if (out.size() + got > MAX_MANIFEST_BYTES) return null;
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

    private void download(String url, File part, long expected) throws IOException {
        download(url, part, expected, false);
    }

    /** @param forLayout true 时进度写 {@code layoutPercent}，否则写手柄页的 {@code percent}。 */
    private void download(String url, File part, long expected, boolean forLayout) throws IOException {
        HttpURLConnection connection = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", UA);
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            String type = connection.getContentType();
            if (type != null && type.toLowerCase(Locale.US).contains("text/html")) {
                throw new IOException("返回网页而非插件文件");
            }
            long total = connection.getContentLength() > 0 ? connection.getContentLength() : expected;
            in = connection.getInputStream();
            out = new FileOutputStream(part);
            byte[] buffer = new byte[16384];
            long done = 0;
            int got;
            long lastPost = 0L;
            while ((got = in.read(buffer)) > 0) {
                out.write(buffer, 0, got);
                done += got;
                if (done > MAX_PLUGIN_BYTES) throw new IOException("文件过大");
                if (total > 0) {
                    int shown = (int) Math.min(99L, done * 100L / total);
                    if (forLayout) {
                        if (shown != layoutPercent) {
                            layoutPercent = shown;
                            long now = System.currentTimeMillis();
                            if (now - lastPost > 120L) {
                                lastPost = now;
                                notifyChanged();
                            }
                        }
                    } else if (shown != percent) {
                        percent = shown;
                        long now = System.currentTimeMillis();
                        if (now - lastPost > 120L) {
                            lastPost = now;
                            notifyChanged();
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

    /* ---------------- 文件与摘要 ---------------- */

    private static void ensureDir(File dir) {
        if (dir != null && !dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
    }

    private static void delete(File file) {
        if (file != null && file.exists()) //noinspection ResultOfMethodCallIgnored
            file.delete();
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static String readText(File file) {
        byte[] data = readBytes(file, MAX_MANIFEST_BYTES);
        return data == null ? null : new String(data, StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(File file, long max) {
        if (file == null || !file.isFile()) return null;
        InputStream in = null;
        try {
            if (file.length() > max) return null;
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int got;
            while ((got = in.read(buffer)) > 0) {
                if (out.size() + got > max) return null;
                out.write(buffer, 0, got);
            }
            return out.toByteArray();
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

    static String sha256(File file) throws IOException {
        InputStream in = null;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            in = new FileInputStream(file);
            byte[] buffer = new byte[16384];
            int got;
            while ((got = in.read(buffer)) > 0) digest.update(buffer, 0, got);
            return hex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IOException("SHA-256 unavailable");
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    static String sha256(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException error) {
            return "";
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(Character.forDigit((b >> 4) & 0xF, 16));
            out.append(Character.forDigit(b & 0xF, 16));
        }
        return out.toString();
    }

    private void notifyChanged() {
        main.post(new Runnable() {
            @Override public void run() {
                for (Listener listener : listeners) listener.onPluginState();
            }
        });
    }
}
