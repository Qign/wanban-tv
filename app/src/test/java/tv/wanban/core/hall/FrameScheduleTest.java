package tv.wanban.core.hall;

import org.junit.Test;
import static org.junit.Assert.*;

public class FrameScheduleTest {
    @Test public void idleOnlyWakesAtMinuteBoundary() {
        assertEquals(60000L, FrameSchedule.delay(true, false, false, false, false, Long.MAX_VALUE, 60000));
        assertEquals(1L, FrameSchedule.delay(true, false, false, false, false, Long.MAX_VALUE, 119999));
    }

    @Test public void backgroundStopsEvenDuringPlayAndGamesKeepTheirCadence() {
        assertEquals(FrameSchedule.STOP, FrameSchedule.delay(false, true, false, true, true, 10, 0));
        assertEquals(FrameSchedule.VSYNC, FrameSchedule.delay(true, true, false, false, false, 10, 0));
        assertEquals(32, FrameSchedule.delay(true, false, true, false, false, Long.MAX_VALUE, 0));
    }

    @Test public void progressAndTimedUiUseEarliestDeadline() {
        WeakToast toast = new WeakToast();
        toast.post("A", 100);
        toast.post("B", 500);
        assertEquals(250, FrameSchedule.delay(true, false, false, true, true, toast.nextExpiryDelay(500), 0));
        assertEquals(100, FrameSchedule.delay(true, false, false, true, true, toast.nextExpiryDelay(5000), 0));
        assertEquals(1, toast.visible(5100).size());
        assertEquals(400, toast.nextExpiryDelay(5100));
        assertEquals(1000, FrameSchedule.delay(true, false, false, false, true, Long.MAX_VALUE, 0));
    }
}
