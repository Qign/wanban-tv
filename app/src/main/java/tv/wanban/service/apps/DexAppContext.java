package tv.wanban.service.apps;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

import tv.wanban.sdk.AppContext;
import tv.wanban.sdk.Capabilities;
import tv.wanban.sdk.AppCallback;
import tv.wanban.sdk.AppFiles;
import tv.wanban.sdk.AppTask;
import tv.wanban.sdk.HttpRequest;
import tv.wanban.sdk.HttpResponse;
import tv.wanban.sdk.PauseAction;
import tv.wanban.service.market.SourceIndex;

/**
 * C-02: host implementation of {@link AppContext} for one installed mini-app.
 *
 * <p>Viewport is the fixed 1280×720 design space the hall already draws in; persistence
 * is namespaced per app id; capabilities not declared by the manifest degrade to the
 * documented no-op behaviour (save → null/ignored, bestscore → 0, audio → silent).
 */
final class DexAppContext implements AppContext {
    static final int DESIGN_WIDTH = 1280, DESIGN_HEIGHT = 720;

    private final SourceIndex.Item item;
    private final File assetsRoot;
    private final SharedPreferences prefs;
    private final DexRuntime.ToastSink toastSink;
    private final AppAudio audio;
    private final AppSession session;
    private final AppFiles files;
    private AppDevices devices;
    private final PlayerBindings players;
    private Runnable inputReset = () -> { };
    private DexRuntime.UiSink uiSink;
    private AppSession.Failure failure;
    private PauseAction[] actions = new PauseAction[0];
    private int columns = 4;
    private AppCallback<String> actionCallback;

    DexAppContext(Context context, SourceIndex.Item item, File appDir,
                  DexRuntime.ToastSink toastSink, boolean soundEnabled) {
        this.item = item;
        devices = new AppDevices(context);
        this.assetsRoot = new File(appDir, "assets");
        /* 存档按 app id 命名、与版本目录无关：更新换版本时分数与键值原样保留。 */
        this.prefs = AppDataStore.prefs(context, item.id);
        this.toastSink = toastSink;
        audio = new AppAudio(new File(assetsRoot, "audio"), SoundPoolBackend::new);
        audio.setEnabled(soundEnabled);
        Handler main = new Handler(Looper.getMainLooper());
        session = new AppSession(command -> main.post(command), error -> {
            if (failure != null) failure.failed(error);
        });
        players = new PlayerBindings(()->devices.controllers(), ()->canIUse(Capabilities.PLAYERS),
                ()->inputReset.run());
        files = new AppFileStore(AppDataStore.dataDir(context.getFilesDir(), item.id), session);
    }

    void bind(DexRuntime.UiSink uiSink, AppSession.Failure failure) {
        this.uiSink = uiSink; this.failure = failure;
    }

    @Override public boolean supportsCapability(String name) {
        if (Capabilities.UI.equals(name)) return uiSink != null;
        return AppCapabilities.supports(name, toastSink != null);
    }

    @Override public boolean canIUse(String name) {
        return !session.closed && supportsCapability(name) && item.hasCapability(name);
    }

    void bindDevices(AppDevices devices,Runnable reset) { this.devices=devices; inputReset=reset; }
    void refreshPlayers() { if(canIUse(Capabilities.PLAYERS))players.controllers(); }
    int playerFor(int deviceId) { return canIUse(Capabilities.PLAYERS)?players.playerFor(deviceId):0; }
    @Override public tv.wanban.sdk.AppPlayers players() { return canIUse(Capabilities.PLAYERS)?players:null; }
    @Override public tv.wanban.sdk.DeviceInfo deviceInfo() {
        if(!canIUse(Capabilities.DEVICE_INFO))return null;
        return devices.snapshot(canIUse(Capabilities.PLAYERS)?players.controllers():devices.controllers());
    }
    @Override public tv.wanban.sdk.AppJobs jobs() { return canIUse(Capabilities.TASKS)?session:null; }

    void trimAudioMemory() { audio.trimMemory(); }
    void setSoundEnabled(boolean enabled) { audio.setEnabled(enabled); }
    void pause() { audio.pause(); }
    void resume() { audio.resume(); }
    void close() {
        session.close();
        players.clear();
        actions = new PauseAction[0]; actionCallback = null;
        if (uiSink != null) uiSink.close(item.id);
        audio.close();
    }

    PauseAction[] actions() { return actions.clone(); }
    int columns() { return columns; }
    void activate(String id) {
        for (PauseAction action : actions) if (action.enabled && action.id.equals(id)) {
            session.deliver(actionCallback, id, null);
            return;
        }
    }

    @Override public void setPauseActions(PauseAction[] provided, int columns, AppCallback<String> callback) {
        if (!canIUse(Capabilities.PAUSE_MENU)) return;
        java.util.ArrayList<PauseAction> valid = new java.util.ArrayList<>();
        java.util.HashSet<String> ids = new java.util.HashSet<>();
        if (provided != null) for (PauseAction action : provided) {
            if (action == null || action.id == null || action.id.trim().isEmpty()
                    || action.id.length() > 64 || action.label == null || action.label.trim().isEmpty()
                    || !ids.add(action.id)) continue;
            String label = action.label.replace('\n', ' ').replace('\r', ' ').trim();
            valid.add(new PauseAction(action.id, label.substring(0, Math.min(80, label.length())), action.enabled));
        }
        this.actions = valid.toArray(new PauseAction[0]);
        this.columns = Math.max(1, Math.min(6, columns));
        this.actionCallback = callback;
        if (uiSink != null) uiSink.changed(item.id);
    }

    @Override public AppTask request(HttpRequest request, AppCallback<HttpResponse> callback) {
        return session.submit(job -> {
            if (!canIUse(Capabilities.NETWORK)) throw new IOException("CAPABILITY_UNAVAILABLE");
            return AppHttp.execute(request, job);
        }, callback);
    }
    @Override public AppFiles files() { return canIUse(Capabilities.FILES) ? files : null; }
    @Override public void showMessage(String title, String message) {
        showUi(0, title, message, null, 0, null);
    }
    @Override public void showConfirm(String title, String message, AppCallback<Boolean> callback) {
        showUi(1, title, message, null, 0,
                (result, error) -> session.deliver(callback, result != null && result == 1, error));
    }
    @Override public void showChoice(String title, String[] options, int selected, AppCallback<Integer> callback) {
        if (options == null || options.length == 0) {
            session.deliver(callback, -1, "INVALID_OPTIONS"); return;
        }
        String[] copy = options.clone();
        for (int i = 0; i < copy.length; i++) copy[i] = shortText(copy[i], 120);
        showUi(2, title, "", copy, selected, callback);
    }
    private void showUi(int kind, String title, String message, String[] options, int selected,
                        AppCallback<Integer> callback) {
        if (!canIUse(Capabilities.UI)) {
            session.deliver(callback, -1, "CAPABILITY_UNAVAILABLE"); return;
        }
        boolean shown = uiSink.show(item.id, kind, shortText(title, 120), shortText(message, 16384),
                options, selected, (result, error) -> session.deliver(callback, result, error));
        if (!shown) session.deliver(callback, -1, "UI_BUSY");
    }
    private static String shortText(String value, int max) {
        if (value == null) return "";
        return value.substring(0, Math.min(max, value.length()));
    }

    @Override public int designWidth() { return DESIGN_WIDTH; }

    @Override public int designHeight() { return DESIGN_HEIGHT; }

    @Override public InputStream openAsset(String path) throws IOException {
        if (path == null || path.isEmpty()) throw new FileNotFoundException("empty asset path");
        File target = new File(assetsRoot, path);
        String root = assetsRoot.getCanonicalPath() + File.separator;
        String canonical = target.getCanonicalPath();
        if (!canonical.startsWith(root)) throw new FileNotFoundException("asset escapes package: " + path);
        if (!target.isFile()) throw new FileNotFoundException(path);
        return new FileInputStream(target);
    }

    @Override public String saveGet(String key) {
        if (!item.hasCapability(Capabilities.SAVE) || key == null) return null;
        return prefs.getString("s." + key, null);
    }

    @Override public void savePut(String key, String value) {
        if (!item.hasCapability(Capabilities.SAVE) || key == null) return;
        prefs.edit().putString("s." + key, value).apply();
    }

    @Override public void saveRemove(String key) {
        if (!item.hasCapability(Capabilities.SAVE) || key == null) return;
        prefs.edit().remove("s." + key).apply();
    }

    @Override public int bestScore() {
        if (!item.hasCapability(Capabilities.BESTSCORE)) return 0;
        return prefs.getInt("best_score", 0);
    }

    @Override public void submitScore(int score) {
        if (!item.hasCapability(Capabilities.BESTSCORE)) return;
        if (score > bestScore()) prefs.edit().putInt("best_score", score).apply();
    }

    @Override public void playAudio(String name) {
        if (canIUse(Capabilities.AUDIO)) audio.play(name);
    }

    @Override public void toast(String text) {
        /* Capability toast: declared mini-apps route short tips to the host WeakToast. */
        if (!DexRuntime.acceptsToast(item) || toastSink == null || text == null) return;
        String value = text.trim();
        if (!value.isEmpty()) toastSink.show(value);
    }
}
