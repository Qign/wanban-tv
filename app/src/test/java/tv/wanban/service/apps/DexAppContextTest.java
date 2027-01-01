package tv.wanban.service.apps;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import tv.wanban.service.market.SourceIndex;
import static org.junit.Assert.*;

/** Exercise the real context and data ownership with an in-memory Android preferences adapter. */
public class DexAppContextTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final class MemoryContext extends ContextWrapper {
        final File root;
        final Map<String, SharedPreferences> stores = new HashMap<>();
        MemoryContext(File root) { super(null); this.root = root; }
        @Override public Context getApplicationContext() { return this; }
        @Override public File getFilesDir() { return root; }
        @Override public ApplicationInfo getApplicationInfo() {
            ApplicationInfo info = new ApplicationInfo(); info.dataDir = root.getPath(); return info;
        }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return stores.computeIfAbsent(name, ignored -> preferences());
        }
    }

    private static SharedPreferences preferences() {
        Map<String, Object> data = new HashMap<>();
        return (SharedPreferences) Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),
                new Class<?>[] {SharedPreferences.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getAll": return new HashMap<>(data);
                case "getString": case "getInt": return data.getOrDefault(args[0], args[1]);
                case "edit":
                    Map<String, Object> writes = new HashMap<>();
                    boolean[] clear = {false};
                    return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                            new Class<?>[] {SharedPreferences.Editor.class}, (editor, edit, values) -> {
                        String action = edit.getName();
                        if (action.equals("clear")) clear[0] = true;
                        else if (action.equals("remove")) writes.put((String) values[0], null);
                        else if (action.startsWith("put")) writes.put((String) values[0], values[1]);
                        else if (action.equals("commit") || action.equals("apply")) {
                            if (clear[0]) data.clear();
                            for (Map.Entry<String, Object> row : writes.entrySet()) {
                                if (row.getValue() == null) data.remove(row.getKey());
                                else data.put(row.getKey(), row.getValue());
                            }
                            return action.equals("commit") ? true : null;
                        }
                        return editor;
                    });
                default: throw new AssertionError("unexpected preferences method " + method);
            }
        });
    }

    private SourceIndex.Item item(String id, String caps) throws Exception {
        return SourceIndex.parsePackageItem("{\"version\":2,\"items\":[{\"id\":\"" + id
                + "\",\"name\":\"Pilot\",\"type\":\"game\",\"kind\":\"DEX\",\"version\":\"1.0.0\","
                + "\"entry\":\"tv.wanban.Pilot\",\"capabilities\":[" + caps + "]}]}");
    }

    @Test public void twoPilotsKeepTheirDataAcrossUpdateAndRemoval() throws Exception {
        MemoryContext host = new MemoryContext(tmp.getRoot());
        SourceIndex.Item hextd = item("tv.wanban.hextd", "\"save\",\"bestscore\"");
        SourceIndex.Item plane = item("tv.wanban.plane", "\"save\",\"bestscore\"");
        DexAppContext one = new DexAppContext(host, hextd, tmp.newFolder("one"), null, false);
        DexAppContext two = new DexAppContext(host, plane, tmp.newFolder("two"), null, false);
        one.savePut("visits", "7"); two.savePut("visits", "3");
        one.submitScore(100); two.submitScore(200); two.submitScore(20);
        one.close();
        DexAppContext updated = new DexAppContext(host, hextd, tmp.newFolder("updated"), null, false);
        assertEquals("7", updated.saveGet("visits")); assertEquals(100, updated.bestScore());
        assertEquals("3", two.saveGet("visits")); assertEquals(200, two.bestScore());
        AppDataStore.clear(host, hextd.id);
        assertNull(updated.saveGet("visits")); assertEquals(0, updated.bestScore());
        assertEquals("3", two.saveGet("visits")); assertEquals(200, two.bestScore());
    }

    @Test public void undeclaredServicesDegradeAndToastNeedsAnActualSink() throws Exception {
        MemoryContext host = new MemoryContext(tmp.getRoot());
        StringBuilder tip = new StringBuilder();
        DexAppContext none = new DexAppContext(host, item("tv.wanban.none", ""), tmp.newFolder("none"),
                tip::append, false);
        assertTrue(none.supportsCapability("save")); assertFalse(none.canIUse("save"));
        none.savePut("key", "value"); none.submitScore(99); none.toast("hidden"); none.playAudio("hit.wav");
        assertNull(none.players());assertNull(none.deviceInfo());assertNull(none.jobs());
        assertNull(none.saveGet("key")); assertEquals(0, none.bestScore()); assertEquals("", tip.toString());
        SourceIndex.Item declared = item("tv.wanban.tips", "\"toast\",\"audio\"");
        DexAppContext actual = new DexAppContext(host, declared, tmp.newFolder("tips"), tip::append, false);
        assertTrue(actual.canIUse("toast")); assertTrue(actual.canIUse("audio")); // Muting is not lack of support.
        actual.toast("  visible  "); assertEquals("visible", tip.toString());
        DexAppContext missing = new DexAppContext(host, declared, tmp.newFolder("missing"), null, false);
        assertFalse(missing.supportsCapability("toast")); assertFalse(missing.canIUse("toast"));
    }
}
