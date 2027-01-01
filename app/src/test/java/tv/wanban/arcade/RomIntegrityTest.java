package tv.wanban.arcade;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import java.security.MessageDigest;
import tv.wanban.service.rom.RomStore;
import static org.junit.Assert.*;

public class RomIntegrityTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void checksumAndSizeAreCheckedBeforeAcceptingDownloadedBytes() throws Exception {
        File file=temp.newFile();byte[] bytes=new byte[4096];bytes[10]=123;Files.write(file.toPath(),bytes);
        StringBuilder digest=new StringBuilder();for(byte value:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format("%02x",value&255));
        assertTrue(RomStore.verified(file,4096,digest.toString()));
        assertFalse(RomStore.verified(file,4095,digest.toString()));
        assertTrue(RomStore.verified(file,4096,""));
        bytes[20]=1;Files.write(file.toPath(),bytes);assertFalse(RomStore.verified(file,4096,digest.toString()));
    }
}
