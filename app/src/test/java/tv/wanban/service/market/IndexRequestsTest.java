package tv.wanban.service.market;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import tv.wanban.service.plugin.PluginIndex;
import tv.wanban.service.web.WebAppConfig;

import static org.junit.Assert.*;

public class IndexRequestsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void lateResponsesCannotPublishAfterSwitchOrSwitchBack() throws Exception {
        IndexRequests gate = new IndexRequests();
        File a = new File(tmp.getRoot(), "a.json");
        File b = new File(tmp.getRoot(), "b.json");
        IndexRequests.Request first = gate.begin("a", "https://a.test/index", a);
        IndexRequests.Request second = gate.begin("b", "https://b.test/index", b);
        assertTrue(gate.save(second, "current"));
        assertFalse(gate.save(first, "stale"));
        assertFalse(a.exists());
        IndexRequests.Request third = gate.begin("a", first.manifest, a);
        assertFalse(gate.accepts(first));
        assertFalse(gate.save(second, "stale"));
        assertEquals("current", new String(Files.readAllBytes(b.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(gate.save(third, "latest"));
        assertFalse(gate.save(first, "stale"));
        assertEquals("latest", new String(Files.readAllBytes(a.toPath()), java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void manualCheckSupersedesStartupAndCancelRejectsQueuedCommit() throws Exception {
        IndexRequests gate = new IndexRequests();
        File file = new File(tmp.getRoot(), "a.json");
        IndexRequests.Request old = gate.begin("a", "https://a.test", file);
        IndexRequests.Request check = gate.begin("a", "https://a.test", file);
        assertFalse(gate.save(old, "old"));
        assertTrue(gate.accepts(check));
        gate.cancel();
        assertFalse(gate.save(check, "cancelled"));
        assertFalse(file.exists());
    }

    @Test public void failedReplacementKeepsExistingDirectoryAndCleansTemp() throws Exception {
        File dir = tmp.newFolder("installed.json");
        File marker = new File(dir, "previous");
        assertTrue(marker.createNewFile());
        assertFalse(AtomicText.write(dir, "new"));
        assertTrue(marker.exists());
        assertEquals(1, tmp.getRoot().list().length);
    }

    @Test public void repeatedAtomicWritesReplaceOldContent() throws Exception {
        File file = new File(tmp.getRoot(), "installed.json");
        assertTrue(AtomicText.write(file, "old"));
        assertTrue(AtomicText.write(file, "new"));
        assertEquals("new", new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(1, tmp.getRoot().list().length);
    }

    @Test public void invalidWebAndPluginListsAreRejectedBeforeCaching() throws Exception {
        for (String suffix : new String[]{"}", ",\"items\":{}}", ",\"items\":[{}]}"}) {
            try {
                WebAppConfig.install("{\"version\":2" + suffix, null);
                fail("web " + suffix);
            } catch (MiniJson.ParseException expected) { }
            try {
                PluginIndex.parseForCache("{\"version\":1,\"repo\":\"https://example.test\"" + suffix);
                fail("plugin " + suffix);
            } catch (MiniJson.ParseException expected) { }
        }
        assertTrue(PluginIndex.parseForCache("{\"version\":1,\"repo\":\"https://example.test\",\"items\":[]}").items.isEmpty());
    }
}
