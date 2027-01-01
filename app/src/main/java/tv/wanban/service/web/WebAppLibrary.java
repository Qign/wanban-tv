package tv.wanban.service.web;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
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
 * 断网时只用上次缓存；首次启动且无网时不预置网页条目。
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
    private volatile boolean checking;
    private int requestVersion;
    private final java.util.concurrent.atomic.AtomicInteger dataVersion =
            new java.util.concurrent.atomic.AtomicInteger();

    private WebAppLibrary(Context context) {
        this.context = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        this.cacheFile = new File(new File(this.context.getFilesDir(), "market"), "webapps.json");
        this.main = new Handler(Looper.getMainLooper());
        /* 缓存读盘挪后台，首帧不等在线网页应用清单。 */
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
    public boolean hasCatalog(){return !lastText.isEmpty();}
    public boolean sourceEnabled(){
        tv.wanban.service.market.MarketSources.Source source=tv.wanban.service.market.MarketSources.load(context)
                .byId(tv.wanban.core.hall.PersonalLibrary.WEB_SOURCE);
        return source!=null&&source.enabled;
    }
    public boolean checkForUpdates(){
        if(checking||!sourceEnabled())return false;
        checking=true;refreshRemote(true);return true;
    }

    private void refreshRemote() {
        main.post(()->{if(sourceEnabled()&&!checking)refreshRemote(false);});
    }
    private void refreshRemote(boolean manual){
        final int request=++requestVersion;
        pool.execute(()->{
            final String text=httpGetText(MANIFEST_URL);
            main.post(()->{
                if(request!=requestVersion)return;
                boolean valid=text!=null&&sourceEnabled()&&install(text,false);
                if(manual){
                    checking=false;
                    tv.wanban.service.market.MarketRefresh.shared.complete(
                            tv.wanban.core.hall.PersonalLibrary.WEB_SOURCE,"网页小应用",valid?"":"网络或清单不可用",
                            java.util.Arrays.asList(WebGameModule.ids()));
                }
                dataVersion.incrementAndGet();View view=target;if(view!=null)view.postInvalidate();
            });
        });
    }

    /** 主线程解析并安装清单；任何坏条目只跳过自身，整份拒绝时保留旧缓存状态。 */
    private boolean install(String text, boolean fromCache) {
        if (text == null || text.trim().isEmpty()) return false;
        if (text.equals(lastText))return true;
        if (fromCache && !lastRemoteText.isEmpty()) return true;
        List<String> warnings = new ArrayList<String>();
        try {
            int installed = WebAppConfig.install(text, warnings);
            for (String warning : warnings) Log.w(TAG, "webapps: " + warning);
            lastText = text;
            if (!fromCache) {
                lastRemoteText = text;
                pool.execute(() -> {
                    if (!tv.wanban.service.market.AtomicText.write(cacheFile, text)) Log.w(TAG, "webapps cache write failed");
                });
            }
            dataVersion.incrementAndGet();
            Log.i(TAG, "webapps installed: " + installed);
            View view = target;
            if (view != null) view.postInvalidate();
            return true;
        } catch (Exception error) {
            Log.e(TAG, "webapps rejected: " + error.getMessage());
            return false;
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
}
