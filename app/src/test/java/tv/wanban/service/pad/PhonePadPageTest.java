package tv.wanban.service.pad;
import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
public class PhonePadPageTest {
    @Test public void knownOldPluginGetsSlotZeroAndLabelSupportWithoutMutatingBytes(){
        String old="<script>setState(\"live\", \"已连接 · \" + (msg.slot || 1) + \"P\");</script>";
        byte[] source=old.getBytes(StandardCharsets.UTF_8);byte[] result=PhonePadPage.withPlayerSlot(source);
        assertEquals(old,new String(source,StandardCharsets.UTF_8));
        String body=new String(result,StandardCharsets.UTF_8);assertTrue(body.contains("typeof msg.slot"));assertTrue(body.contains("未分配"));assertTrue(body.contains("#slot b"));
        assertArrayEquals(result,PhonePadPage.withPlayerSlot(result));
    }
    @Test public void customAndCurrentPagesRemainByteIdentical(){
        byte[] page="<html>custom player UI</html>".getBytes(StandardCharsets.UTF_8);
        assertSame(page,PhonePadPage.withPlayerSlot(page));
    }
    @Test public void phoneStatusUsesActualAssignedPlayer(){
        PhonePadLink link=new PhonePadLink();link.connected=true;link.setPlayerSlot(2);assertEquals("已连接 · P2",link.shortStatus(0));
        link.setPlayerSlot(0);assertEquals("已连接 · 未分配",link.shortStatus(0));link.setPlayerSlot(4);assertTrue(link.statusText(0).contains("P4"));
    }
}
