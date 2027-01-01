package tv.wanban.testing;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipFile;
import tv.wanban.sdk.AppContext;
import tv.wanban.service.apps.AppDataStore;
import tv.wanban.service.apps.AppInstallRecord;
import tv.wanban.service.apps.AppLibrary;
import tv.wanban.service.apps.DexInstaller;
import tv.wanban.service.apps.DexRuntime;
import tv.wanban.service.market.AtomicText;
import tv.wanban.service.market.SourceIndex;

/** On-device contract probe. Uses a separate files root AND preference namespace.
 * Stage the four .wba fixtures plus index.json in app/build/pilot-test-assets.
 * Can run unchanged against 0.5.5.10 and 0.5.5.11 to test both ABI directions. */
public final class PlatformPilotInstrumentation extends Instrumentation {
    private static final String HEX = "tv.wanban.hextd", PLANE = "tv.wanban.plane";
    private Bundle arguments;
    private Context isolated;
    private AppLibrary library;
    private DexRuntime runtime;
    private Canvas canvas;
    private boolean expectAudio;
    private int checks;
    private final StringBuilder report = new StringBuilder();

    @Override public void onCreate(Bundle args) { arguments = args; start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            expectAudio = Boolean.parseBoolean(arguments.getString("expectAudio", "true"));
            Context target = getTargetContext();
            File root = new File(target.getCacheDir(), "platform-pilot-" + System.currentTimeMillis());
            check(root.mkdirs(), "isolated workspace created");
            String prefix = root.getName() + ".";
            isolated = new ContextWrapper(target) {
                @Override public Context getApplicationContext() { return this; }
                @Override public File getFilesDir() { return new File(root, "files"); }
                @Override public File getCacheDir() { return new File(root, "cache"); }
                @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                    return target.getSharedPreferences(prefix + name, mode);
                }
                @Override public boolean deleteSharedPreferences(String name) {
                    return target.deleteSharedPreferences(prefix + name);
                }
            };
            check(isolated.getFilesDir().mkdirs(), "isolated app files created");
            check(isolated.getCacheDir().mkdirs(), "isolated cache created");
            onMain(() -> {
                library = AppLibrary.load(isolated);
                runtime = new DexRuntime(isolated);
                runtime.setToastSink(text -> report.append("toast: ").append(text).append('\n'));
                if (expectAudio) DexRuntime.class.getMethod("setSoundEnabled", boolean.class).invoke(runtime, true);
                canvas = new Canvas(Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888));
            });
            if (Boolean.parseBoolean(arguments.getString("catalog", "false"))) {
                String[] assets = getContext().getAssets().list("compat-apps");
                check(assets != null && assets.length > 0, "catalog WBA fixtures present");
                for (String asset : assets) {
                    String id = install("compat-apps/" + asset, false);
                    onMain(() -> exercise(id));
                }
                report.append("PASS ").append(checks).append(" checks; catalog=")
                        .append(assets.length).append(" WBA packages\n");
                result.putString("stream", report.toString());
                finish(Activity.RESULT_OK, result);
                return;
            }
            install("hextd-old.wba", false);
            install("plane-old.wba", false);
            onMain(() -> {
                exercise(HEX); exercise(PLANE);
                AppDataStore.prefs(isolated, HEX).edit().putString("s.probe", "hex").putInt("best_score", 111).commit();
                AppDataStore.prefs(isolated, PLANE).edit().putString("s.probe", "plane").putInt("best_score", 222).commit();
            });
            install("hextd-new.wba", true); // Plane stays on its old package.
            onMain(() -> {
                exercise(HEX); exercise(PLANE);
                check(library.installedVersion(PLANE).equals("0.1.2"), "updating hex keeps plane version");
                check(AppDataStore.prefs(isolated, HEX).getInt("best_score", 0) == 111, "hex score survives update");
                check("hex".equals(AppDataStore.prefs(isolated, HEX).getString("s.probe", null)), "hex save survives update");
            });
            install("plane-new.wba", true);
            for (String id : new String[] {HEX, PLANE}) {
                onMain(() -> {
                    check(runtime.start(id, SystemClock.uptimeMillis()), "new package starts: " + id);
                    AppContext ctx = appContext(id);
                    check(canUse(ctx, "audio") == expectAudio, "audio query follows host implementation");
                    check(!canUse(ctx, "future.feature"), "unknown capability unavailable");
                    check((id.equals(HEX) ? "hex" : "plane").equals(ctx.saveGet("probe")), "isolated save via SDK");
                    ctx.playAudio(id.equals(HEX) ? "build.wav" : "hit.wav");
                });
                Thread.sleep(400); // Let real SoundPool decoding complete on the main looper.
                onMain(() -> {
                    if (expectAudio) {
                        Object audio = field(appContext(id), "audio");
                        check(!((java.util.Set<?>) field(audio, "ready")).isEmpty(), "real SoundPool decoded package audio");
                        check(streamCount(audio) > 0, "real SoundPool accepted playback");
                        runtime.pause(id, SystemClock.uptimeMillis());
                        check(streamCount(audio) == 0, "pause stops all effect streams");
                        runtime.resume(id, SystemClock.uptimeMillis());
                        appContext(id).playAudio(id.equals(HEX) ? "build.wav" : "hit.wav");
                        DexRuntime.class.getMethod("setSoundEnabled", boolean.class).invoke(runtime, false);
                        check(streamCount(audio) == 0, "shared mute stops effect streams");
                        check(canUse(appContext(id), "audio"), "muting does not change capability support");
                        DexRuntime.class.getMethod("setSoundEnabled", boolean.class).invoke(runtime, true);
                        runtime.stop(id);
                        check(field(audio, "backend") == null, "exit releases native player");
                    } else runtime.stop(id);
                    runtime.evict(id);
                });
            }
            onMain(() -> {
                int planeScore = AppDataStore.prefs(isolated, PLANE).getInt("best_score", 0);
                check(planeScore >= 222, "plane score survives update and gameplay");
                check(library.remove(HEX), "remove hex through host library");
                check(library.installedVersion(HEX) == null, "removed app is unregistered");
                check(library.installedVersion(PLANE).equals("0.1.3"), "plane version unaffected by removal");
                check("plane".equals(AppDataStore.prefs(isolated, PLANE).getString("s.probe", null)), "plane save unaffected by removal");
                check(AppDataStore.prefs(isolated, PLANE).getInt("best_score", 0) == planeScore, "plane score unaffected by removal");
                exercise(PLANE);
            });
            report.append("PASS ").append(checks).append(" checks; expectAudio=").append(expectAudio).append('\n');
            result.putString("stream", report.toString());
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("stream", report + "\nFAIL: " + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private String install(String asset, boolean updating) throws Exception {
        File part = new File(isolated.getCacheDir(), new File(asset).getName());
        try (InputStream input = getContext().getAssets().open(asset); FileOutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[8192]; int n;
            while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
        }
        SourceIndex.Item packaged;
        try (ZipFile zip = new ZipFile(part); InputStream input = zip.getInputStream(zip.getEntry("manifest.json"))) {
            packaged = SourceIndex.parsePackageItem(read(input));
        }
        SourceIndex.Item expected = packaged;
        if (updating) {
            try (InputStream input = getContext().getAssets().open("index.json")) {
                for (SourceIndex.Item item : SourceIndex.parseSource(read(input), "pilot").items)
                    if (item.id.equals(packaged.id)) expected = item;
            }
        }
        DexInstaller.install(part, expected, isolated.getFilesDir());
        SourceIndex.Item item = packaged;
        onMain(() -> {
            runtime.evict(item.id);
            String previous = library.installedVersion(item.id);
            AppInstallRecord record = new AppInstallRecord(item.version, previous, "pilot", System.currentTimeMillis());
            check(AtomicText.write(DexInstaller.recordFile(isolated.getFilesDir(), item.id), record.toJson()), "install record committed");
            map(library, "records").put(item.id, record);
            map(library, "localItems").put(item.id, item);
            Method register = AppLibrary.class.getDeclaredMethod("ensureMetadata", String.class, SourceIndex.Item.class);
            register.setAccessible(true); register.invoke(library, item.id, item);
        });
        return item.id;
    }

    private void exercise(String id) throws Exception {
        long now = SystemClock.uptimeMillis();
        check(runtime.start(id, now), "start/dex load: " + id);
        runtime.draw(canvas, id, now + 16);
        // Exercise the hall's actual dispatch path, not just the legacy key methods.
        // Reflection keeps this probe runnable on hosts predating normalized input.
        try {
            Method input = DexRuntime.class.getMethod("onInput", String.class, String.class,
                    int.class, long.class, int.class, String.class, int.class);
            input.invoke(runtime, id, "confirm", 0, now + 17, 11, "gamepad", 0);
            check(!runtime.blocked(id), "normalized key down compatible: " + id);
            input.invoke(runtime, id, "confirm", 1, now + 18, 11, "gamepad", 0);
            check(!runtime.blocked(id), "normalized key up compatible: " + id);
            if ("tv.wanban.platformprobe".equals(id)) {
                Object probe = field(field(map(runtime, "loaded").get(id), "app"), "probe");
                check(((String) field(probe, "last")).contains("gamepad #11 / P0"),
                        "new callback retains input device metadata");
            }
        } catch (NoSuchMethodException legacyHost) {
            runtime.onKeyDown(id, "confirm", now + 17); runtime.onKeyUp(id, "confirm", now + 18);
        }
        runtime.releaseInputs(id);
        check(!runtime.blocked(id), "input reset compatible: " + id);
        if ("tv.wanban.platformprobe".equals(id)) {
            Object probe = field(field(map(runtime, "loaded").get(id), "app"), "probe");
            check(((String) field(probe, "last")).startsWith("输入已复位"), "new reset callback invoked");
        }
        runtime.pause(id, now + 20); runtime.resume(id, now + 21);
        runtime.draw(canvas, id, now + 32);
        check(!runtime.blocked(id), "draw/input/pause/resume compatible: " + id);
        runtime.stop(id); runtime.evict(id);
    }

    private AppContext appContext(String id) throws Exception {
        Object loaded = map(runtime, "loaded").get(id);
        Object app = field(loaded, "app");
        return (AppContext) field(field(app, "game"), "ctx");
    }

    private boolean canUse(AppContext context, String name) throws Exception {
        try { return (Boolean) AppContext.class.getMethod("canIUse", String.class).invoke(context, name); }
        catch (NoSuchMethodException legacy) { return false; }
    }

    private static int streamCount(Object audio) throws Exception {
        Object backend = field(audio, "backend"); int count = 0;
        if (backend != null) for (int stream : (int[]) field(backend, "streams")) if (stream != 0) count++;
        return count;
    }

    private static Object field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> map(Object object, String name) throws Exception {
        return (Map<String, Object>) field(object, name);
    }

    private static String read(InputStream input) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; int n;
        while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
        report.append("ok: ").append(message).append('\n');
    }
    interface Checked { void run() throws Exception; }
    private void onMain(Checked task) throws Exception {
        Throwable[] failure = {null};
        runOnMainSync(() -> { try { task.run(); } catch (Throwable error) { failure[0] = error; } });
        if (failure[0] != null) throw new Exception(failure[0]);
    }
}
