package tv.wanban.service.pad;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneMouseTest {
    @Test public void pointerScalesClampsAndRejectsNonFiniteMotion() {
        PhoneMouse mouse=new PhoneMouse();
        assertEquals(959.5f,mouse.x(1920),.01f);
        mouse.move(-10000,10000);
        assertEquals(0,mouse.x(844),0);assertEquals(389,mouse.y(390),0);
        mouse.move(Float.NaN,Float.POSITIVE_INFINITY);
        assertEquals(0,mouse.x(1920),0);assertEquals(1079,mouse.y(1080),0);
    }
    @Test public void duplicateEdgesCannotClickTwiceAndResetReleasesDrag() {
        PhoneMouse mouse=new PhoneMouse();
        assertFalse(mouse.visible());assertFalse(mouse.press(false));
        assertTrue(mouse.press(true));assertFalse(mouse.press(true));
        mouse.move(10,10);assertTrue(mouse.down());
        mouse.reset();assertFalse(mouse.down());assertFalse(mouse.visible());
        assertFalse(mouse.press(false));assertTrue(mouse.press(true));assertTrue(mouse.press(false));
    }
}
