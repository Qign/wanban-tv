package tv.wanban.service.apps;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import dalvik.system.DexClassLoader;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import tv.wanban.sdk.AppContext;
import tv.wanban.sdk.Capabilities;
import tv.wanban.sdk.GameApp;
import tv.wanban.sdk.GameMetadata;
import tv.wanban.sdk.GameRegistry;
import tv.wanban.service.market.SourceIndex;

/**
 * E-07 §4: loads installed {@code .wba} (kind=DEX) mini-apps and runs them as hall games.
 *
 * <p>One {@link DexClassLoader} per app, parented by {@link SdkOnlyClassLoader}; the entry
 * class must be public, non-abstract, constructible with {@code (AppContext)} or {@code ()}
 * and implement {@link GameApp}. Every callback is wrapped: an uncaught exception disables
 * that app for the rest of the session, calls {@code stop()} as a guard, reports to the
 * listener and never retries automatically.
 */
public final class DexRuntime {
    private static final String TAG = "WanbanDex";
    private static final int MAX_STACK_LINES = 6;

    /** 大厅收到异常通知后负责提示并回大厅（post 到主线程，避免在回调中途重入绘制）。 */
    public interface Listener {
        void onAppFailure(String id, String message);
    }

    /** SDK v1 兼容新增 capability: toast —— 宿主弱提示回调，service 层不反向依赖 core.hall。 */
    public interface ToastSink {
        void show(String text);
    }

    public interface UiSink {
        boolean show(String owner, int kind, String title, String message, String[] options,
                     int selected, tv.wanban.sdk.AppCallback<Integer> callback);
        void close(String owner);
        void changed(String owner);
    }
    private UiSink uiSink;
    public void setUiSink(UiSink sink) { uiSink = sink; }
    public tv.wanban.sdk.PauseAction[] pauseActions(String slot) {
        Loaded entry = loaded.get(slot);
        return entry == null ? new tv.wanban.sdk.PauseAction[0] : entry.context.actions();
    }
    public int pauseColumns(String slot) {
        Loaded entry = loaded.get(slot);
        return entry == null ? 4 : entry.context.columns();
    }
    public void activatePauseAction(String slot, String id) {
        Loaded entry = loaded.get(slot);
        if (entry != null) entry.context.activate(id);
    }

    private static final class Loaded {
        final DexClassLoader loader;
        final GameApp app;
        final AppInputDispatch input;
        final DexAppContext context;

        Loaded(DexClassLoader loader, GameApp app, DexAppContext context) {
            this.loader = loader;
            this.app = app;
            this.input = new AppInputDispatch(app);
            this.context = context;
        }
    }

    private final AppDevices devices;
    public void setControllerAvailability(boolean phonePad, boolean virtualPad) {
        boolean changed=devices.phonePad!=phonePad||devices.virtualPad!=virtualPad;
        devices.phonePad=phonePad; devices.virtualPad=virtualPad;
        if(changed) refreshInputDevices();
    }
    public void refreshInputDevices() {
        for(String slot:new java.util.ArrayList<>(loaded.keySet())) {
            Loaded entry=loaded.get(slot);
            if(entry!=null) { entry.context.refreshPlayers(); releaseInputs(slot); }
        }
    }
    public boolean onInput(String slot,String action,int phase,long now,int deviceId,String source,int repeat) {
        Loaded entry=loaded.get(slot);
        if(entry==null||blocked.contains(slot)||action==null)return false;
        try {
            int player=entry.context.playerFor(deviceId);
            return entry.input.onInput(new tv.wanban.sdk.InputEvent(action,phase,source,0,0,repeat,now,deviceId,player));
        } catch(Throwable error) { fail(slot,"onInput",error); return false; }
    }

    public boolean onPointer(String slot, String action, int phase, float x, float y,
                             long now, int deviceId, String source) {
        Loaded entry = loaded.get(slot);
        if (entry == null || blocked.contains(slot)) return false;
        try {
            tv.wanban.sdk.InputEvent event = new tv.wanban.sdk.InputEvent(action, phase, source,
                    x, y, 0, now, deviceId, entry.context.playerFor(deviceId));
            return entry.input.onPointer(tv.wanban.sdk.InputSpec.of(slot), event);
        } catch (Throwable error) { fail(slot, "onPointer", error); return false; }
    }

    private final Context context;
    private final File filesDir;
    private final Handler main;
    private final Map<String, Loaded> loaded = new HashMap<String, Loaded>();
    private final Set<String> blocked = new HashSet<String>();
    private final Map<String, String> messages = new HashMap<String, String>();
    /** 一次性提示（例如自动回滚成功后告知已回退到哪一版），由大厅取走后显示。 */
    private final Map<String, String> notices = new HashMap<String, String>();
    private Listener listener;
    private volatile ToastSink toastSink;
    private boolean soundEnabled;

    public DexRuntime(Context context) {
        Context app = context.getApplicationContext();
        this.context = app == null ? context : app;
        this.filesDir = this.context.getFilesDir();
        devices=new AppDevices(this.context);
        this.main = new Handler(Looper.getMainLooper());
    }

    public void setListener(Listener listener) { this.listener = listener; }

    public void setToastSink(ToastSink toastSink) { this.toastSink = toastSink; }

    /** The Java mini-app category preference controls each effect session. */
    public void setSoundEnabled(boolean enabled) {
        soundEnabled = enabled;
        for (Loaded entry : loaded.values()) entry.context.setSoundEnabled(enabled);
    }

    public void trimAudioMemory() { for(Loaded entry:loaded.values())entry.context.trimAudioMemory(); }

    /** Host/activity disposal; normal app exits release just that app. */
    public void close() {
        for (Loaded entry : loaded.values()) dispose(entry);
        loaded.clear();
    }

    /** 清单是否声明了 capability: toast（纯逻辑，便于单测）。 */
    public static boolean acceptsToast(SourceIndex.Item item) {
        return item != null && item.hasCapability(Capabilities.TOAST);
    }

    /** C-01：分发小应用按注册元数据的 kind 判定，不再看槽位号段。 */
    public static boolean isApp(String slot) {
        if (slot == null || slot.isEmpty()) return false;
        GameMetadata meta = GameRegistry.get().find(slot);
        return meta != null && GameMetadata.KIND_APP.equals(meta.kind);
    }

    public boolean blocked(String slot) { return slot != null && blocked.contains(slot); }

    public String message(String slot) {
        String text = slot == null ? null : messages.get(slot);
        return text == null ? "" : text;
    }

    /** 移除并重装后允许再试：清掉本轮的禁用标记与已加载实例（不自动重试，等下一次显式启动）。 */
    public void unblock(String slot) {
        blocked.remove(slot);
        messages.remove(slot);
    }

    /** 取走并清空一次性提示（自动回滚等）；没有返回空串。 */
    public String takeNotice(String slot) {
        if (slot == null) return "";
        String text = notices.remove(slot);
        return text == null ? "" : text;
    }

    /** 卸载 / 重装 / 更新前丢掉类与实例缓存，关闭旧 loader。 */
    public void evict(String slot) {
        Loaded entry = loaded.remove(slot);
        if (entry != null) dispose(entry);
        unblock(slot);
        notices.remove(slot);
    }

    /** Starts the app on {@code slot}; stop/exit drops its instance and native resources. */
    public boolean start(String slot, long now) {
        if (!isApp(slot) || blocked.contains(slot)) return false;
        Loaded entry = loaded.get(slot);
        if (entry == null) {
            entry = load(slot);
            if (entry == null) return false;
        }
        final Loaded target = entry;
        try {
            target.context.resume();
            target.app.start(now);
            return true;
        } catch (Throwable error) {
            /* 首次启动就抛异常也算新版不可用：切回上一版再试一次，成功则提示已回退。 */
            Loaded recovered = recoverOnStartFailure(slot, now);
            if (recovered != null) return true;
            fail(slot, "start", error);
            return false;
        }
    }

    private Loaded recoverOnStartFailure(String slot, long now) {
        AppLibrary library = AppLibrary.get();
        if (library == null || library.previousVersion(slot) == null) return null;
        SourceIndex.Item item = library.localItem(slot);
        evict(slot);
        String fallback = library.rollback(slot);
        if (fallback == null) return null;
        Loaded retried = load(slot);
        if (retried == null) return null;
        try {
            retried.context.resume();
            retried.app.start(now);
        } catch (Throwable again) {
            evict(slot);
            return null;
        }
        notices.put(slot, "小应用「" + (item == null ? slot : item.name) + "」启动失败，已回退到 v"
                + fallback);
        return retried;
    }

    public void draw(Canvas canvas, String slot, long now) {
        Loaded entry = loaded.get(slot);
        if (entry == null || blocked.contains(slot)) return;
        try {
            entry.app.draw(canvas, now);
        } catch (Throwable error) {
            fail(slot, "draw", error);
        }
    }

    public boolean onKeyDown(String slot, String action, long now) {
        Loaded entry = loaded.get(slot);
        if (entry == null || blocked.contains(slot) || action == null) return false;
        try {
            return entry.app.onKeyDown(action, now);
        } catch (Throwable error) {
            fail(slot, "onKeyDown", error);
            return false;
        }
    }

    public boolean onKeyUp(String slot, String action, long now) {
        Loaded entry = loaded.get(slot);
        if (entry == null || blocked.contains(slot) || action == null) return false;
        try {
            return entry.app.onKeyUp(action, now);
        } catch (Throwable error) {
            fail(slot, "onKeyUp", error);
            return false;
        }
    }

    public void pause(String slot, long now) {
        Loaded entry = loaded.get(slot);
        if (entry == null || blocked.contains(slot)) return;
        releaseInputs(slot);
        entry.context.pause();
        try {
            entry.app.pause(now);
        } catch (Throwable error) {
            fail(slot, "pause", error);
        }
    }

    public void resume(String slot, long now) {
        Loaded entry = loaded.get(slot);
        if (entry == null || blocked.contains(slot)) return;
        try {
            entry.context.resume();
            entry.app.resume(now);
        } catch (Throwable error) {
            fail(slot, "resume", error);
        }
    }

    /** Old WBA entries have no reset callback; new entries can clear held input here. */
    public void releaseInputs(String slot) {
        Loaded entry=loaded.get(slot);
        if(entry==null||blocked.contains(slot))return;
        try { entry.input.releaseInputs(); }
        catch(Throwable error) { fail(slot,"releaseInputs",error); }
    }

    public void stop(String slot) {
        Loaded entry = loaded.remove(slot);
        if (entry != null) dispose(entry);
    }

    /* ---------------- loading ---------------- */

    private Loaded load(String slot) {
        AppLibrary library = AppLibrary.get();
        SourceIndex.Item item = library == null ? null : library.localItem(slot);
        if (item == null) {
            failOnly(slot, "小应用清单缺失");
            return null;
        }
        String active = library.installedVersion(slot);
        String[] error = new String[1];
        Loaded result = loadVersion(slot, item, active, error);
        if (result == null && library.previousVersion(slot) != null) {
            /* 自动回滚：新版首次加载失败，把 active 切回上一版再试一次（A-02 §5.1）。 */
            String fallback = library.rollback(slot);
            if (fallback != null) {
                Log.w(TAG, "rollback " + item.id + " to " + fallback);
                error[0] = null;
                item = library.localItem(slot);
                result = loadVersion(slot, item, fallback, error);
                if (result != null) {
                    notices.put(slot, "小应用「" + item.name + "」加载失败，已回退到 v" + fallback);
                    return result;
                }
            }
        }
        if (result == null) {
            failOnly(slot, error[0] == null ? "小应用「" + item.name + "」尚未安装" : error[0]);
        }
        return result;
    }

    /**
     * 按指定版本目录加载；入口类与能力声明优先读包内 manifest.json（自动回滚时新版索引的
     * entry 与旧版包不一致，必须用旧包自己的声明）。
     */
    private Loaded loadVersion(String slot, SourceIndex.Item item, String version, String[] error) {
        if (version == null || version.isEmpty()) {
            error[0] = "小应用「" + item.name + "」尚未安装";
            return null;
        }
        File dir = DexInstaller.appDir(filesDir, item.id, version);
        File dex = new File(dir, "app.dex");
        if (!dex.isFile()) {
            error[0] = "小应用「" + item.name + "」尚未安装";
            return null;
        }
        File opt = new File(new File(filesDir, "apps"), "dexopt/" + item.id);
        if (!opt.exists() && !opt.mkdirs()) {
            error[0] = "小应用「" + item.name + "」优化目录不可写";
            return null;
        }
        DexClassLoader loader = null;
        DexAppContext appContext = null;
        try {
            SdkOnlyClassLoader parent = new SdkOnlyClassLoader(DexRuntime.class.getClassLoader());
            loader = new DexClassLoader(dex.getAbsolutePath(), opt.getAbsolutePath(), null, parent);
            Class<?> raw = loader.loadClass(item.entry);
            int modifiers = raw.getModifiers();
            boolean usable = Modifier.isPublic(modifiers) && !Modifier.isAbstract(modifiers)
                    && !raw.isInterface() && GameApp.class.isAssignableFrom(raw);
            if (!usable) {
                Log.e(TAG, "bad entry " + item.entry + " for " + item.id);
                close(loader);
                error[0] = "小应用「" + item.name + "」入口无效";
                return null;
            }
            new tv.wanban.service.backup.BackupManager(context).beforeLaunch(item);
            appContext = new DexAppContext(context, item, dir, toastSink, soundEnabled);
            appContext.bindDevices(devices,()->releaseInputs(slot));
            appContext.bind(uiSink, failure -> fail(slot, "service callback", failure));
            GameApp app = construct(raw, appContext);
            Loaded result = new Loaded(loader, app, appContext);
            loaded.put(slot, result);
            return result;
        } catch (Throwable failure) {
            Log.e(TAG, "load " + item.id + " failed: " + brief(failure));
            if (appContext != null) appContext.close();
            close(loader);
            error[0] = "小应用「" + item.name + "」加载失败";
            return null;
        }
    }

    private static GameApp construct(Class<?> raw, AppContext appContext) throws Exception {
        try {
            Constructor<?> withContext = raw.getConstructor(AppContext.class);
            return (GameApp) withContext.newInstance(appContext);
        } catch (NoSuchMethodException noContextCtor) {
            Constructor<?> empty = raw.getConstructor();
            return (GameApp) empty.newInstance();
        }
    }

    /* ---------------- failure isolation ---------------- */

    private void fail(String slot, String method, Throwable error) {
        Log.e(TAG, "app " + slot + " disabled in " + method + ": " + brief(error));
        Loaded entry = loaded.remove(slot);
        if (entry != null) dispose(entry);
        failOnly(slot, "小应用异常已停用（" + method + "）");
    }

    private void failOnly(final String slot, final String message) {
        blocked.add(slot);
        messages.put(slot, message);
        final Listener current = listener;
        if (current != null) {
            main.post(new Runnable() {
                @Override public void run() { current.onAppFailure(slot, message); }
            });
        }
    }

    private static void dispose(Loaded entry) {
        // Silence before stop(): even a failing callback cannot leave native resources alive.
        try { entry.context.close(); } finally {
            try { entry.app.stop(); } catch (Throwable ignored) { }
            close(entry.loader);
        }
    }

    private static void close(DexClassLoader loader) {
        if (loader == null) return;
        if (Build.VERSION.SDK_INT >= 26 && loader instanceof java.io.Closeable) {
            try { ((java.io.Closeable) loader).close(); } catch (Throwable ignored) { }
        }
    }

    private static String brief(Throwable error) {
        StringBuilder out = new StringBuilder(String.valueOf(error));
        StackTraceElement[] trace = error.getStackTrace();
        if (trace != null) {
            int limit = Math.min(MAX_STACK_LINES, trace.length);
            for (int i = 0; i < limit; i++) out.append("\n    at ").append(trace[i]);
        }
        return out.toString();
    }
}
