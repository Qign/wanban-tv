package tv.wanban.service.update;

import java.io.BufferedReader;
import java.io.StringReader;
import org.junit.Test;
import static org.junit.Assert.*;

public class BundledNotesTest {
    private ReleaseInfo read(String text, String version) throws Exception {
        return UpdateCenter.readBundledNotes(new BufferedReader(new StringReader(text)), version, UpdateChannel.BETA);
    }
    @Test public void offlineNotesBelongToInstalledVersion() throws Exception {
        ReleaseInfo info = read("version=0.5.6.6\n- 收藏与下载\n- 手机全屏\n", "0.5.6.6");
        assertNotNull(info);
        assertEquals(2, info.noteItemCount());
    }
    @Test public void staleBundledVersionCannotDescribeInstalledVersion() throws Exception {
        assertNull(read("version=0.5.6.5\n- 旧版本说明\n", "0.5.6.6"));
    }
    @Test public void emptyOrMissingHeaderHasNoNotes() throws Exception {
        assertNull(read("version=0.5.6.6\n\n", "0.5.6.6"));
        assertNull(read("- 没有版本号\n", "0.5.6.6"));
    }
}
