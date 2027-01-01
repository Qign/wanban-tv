package tv.wanban.service.apps;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import tv.wanban.service.market.SourceIndex;
import static org.junit.Assert.*;

/** Parse and install the exact fixture bundled by the Debug startup path. */
public class PlatformBundleTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void bundledIndexAndWbaInstallThroughRealHostValidator()throws Exception {
        File root=new File(System.getProperty("user.dir"));
        if(!new File(root,"src/debug/assets/platform-test").isDirectory())root=new File(root,"app");
        File assets=new File(root,"src/debug/assets/platform-test");
        String json=new String(Files.readAllBytes(new File(assets,"index.json").toPath()),StandardCharsets.UTF_8);
        SourceIndex source=SourceIndex.parseSource(json,"platform-test");
        assertTrue(source.warnings.toString(),source.warnings.isEmpty());assertEquals(1,source.items.size());
        SourceIndex.Item item=source.items.get(0);assertEquals("tv.wanban.platformprobe",item.id);
        assertTrue(item.hasCapability("players"));assertTrue(item.hasCapability("device.info"));assertTrue(item.hasCapability("tasks"));
        File files=temp.newFolder("files");
        try {
            File dir=DexInstaller.install(new File(assets,"0.1.0.wba"),item,files);
            assertTrue(new File(dir,"app.dex").isFile());
            assertTrue(DexInstaller.isInstalled(files,item.id,item.version));
            SourceIndex.Item installed=DexInstaller.installedItem(files,item.id,item.version);
            assertNotNull(installed);assertEquals(item.entry,installed.entry);
        } finally {DexInstaller.deleteApp(files,item.id);}
    }
}
