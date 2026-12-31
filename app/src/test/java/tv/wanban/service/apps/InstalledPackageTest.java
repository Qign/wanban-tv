package tv.wanban.service.apps;

import java.io.File;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import tv.wanban.service.market.AtomicText;
import tv.wanban.service.market.SourceIndex;

import static org.junit.Assert.*;

public class InstalledPackageTest {
    private static final String ID = "tv.wanban.test";
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private void version(String dir, String declared, String layout, String action) throws Exception {
        File root = DexInstaller.appDir(tmp.getRoot(), ID, dir);
        String json = "{\"version\":2,\"items\":[{\"id\":\"" + ID + "\",\"version\":\"" + declared
                + "\",\"type\":\"game\",\"name\":\"Demo\",\"kind\":\"DEX\",\"entry\":\"tv.wanban.TestApp\""
                + ",\"layout\":\"" + layout + "\",\"input\":{\"actions\":[\"" + action + "\"]}}]}";
        assertTrue(AtomicText.write(new File(root, "manifest.json"), json));
        assertTrue(new File(root, "app.dex").createNewFile());
    }

    @Test public void rollbackUsesPreviousLayoutAndActions() throws Exception {
        version("1.0.0", "1.0.0", "centered", "confirm");
        version("2.0.0", "2.0.0", "immersive", "menu");
        AppInstallRecord record = new AppInstallRecord("2.0.0", "1.0.0", "src", 1);
        SourceIndex.Item current = DexInstaller.installedItem(tmp.getRoot(), ID, record.active);
        SourceIndex.Item previous = DexInstaller.installedItem(tmp.getRoot(), ID, record.previous);
        assertTrue(current.immersive());
        assertTrue(current.input.hasAction("menu"));
        assertFalse(previous.immersive());
        assertTrue(previous.input.hasAction("confirm"));
        assertFalse(previous.input.hasAction("menu"));
    }

    @Test public void mismatchedOrMissingPackageNeverSuppliesRuntimeMetadata() throws Exception {
        version("1.0.0", "2.0.0", "centered", "confirm");
        assertNull(DexInstaller.installedItem(tmp.getRoot(), ID, "1.0.0"));
        assertNull(DexInstaller.installedItem(tmp.getRoot(), ID, "2.0.0"));
    }
}
