package tv.wanban.service.apps;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

import tv.wanban.sdk.AppContext;
import tv.wanban.sdk.Capabilities;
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

    DexAppContext(Context context, SourceIndex.Item item, File appDir,
                  DexRuntime.ToastSink toastSink) {
        this.item = item;
        this.assetsRoot = new File(appDir, "assets");
        /* 存档按 app id 命名、与版本目录无关：更新换版本时分数与键值原样保留。 */
        this.prefs = AppDataStore.prefs(context, item.id);
        this.toastSink = toastSink;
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
        /* Capability audio is not supplied in the pilot (C-02 degradation matrix): stay silent. */
    }

    @Override public void toast(String text) {
        /* Capability toast: declared mini-apps route short tips to the host WeakToast. */
        if (!DexRuntime.acceptsToast(item) || toastSink == null || text == null) return;
        String value = text.trim();
        if (!value.isEmpty()) toastSink.show(value);
    }
}
