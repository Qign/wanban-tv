package tv.wanban.service.apps;

import android.graphics.Canvas;
import org.junit.Test;
import tv.wanban.sdk.GameApp;
import tv.wanban.sdk.InputEvent;
import tv.wanban.sdk.InputSpec;
import static org.junit.Assert.*;

public class AppInputDispatchTest {
    public static class LegacyApp implements GameApp {
        int downs, ups;
        String action;
        long time;
        public void start(long now) { }
        public void draw(Canvas canvas, long now) { }
        public boolean onKeyDown(String action, long now) {
            downs++; this.action = action; time = now; return true;
        }
        public boolean onKeyUp(String action, long now) {
            ups++; this.action = action; time = now; return false;
        }
        public void pause(long now) { }
        public void resume(long now) { }
        public void stop() { }
    }

    public static class ModernApp extends LegacyApp {
        InputEvent received;
        int resets;
        @Override public boolean onInput(InputEvent event) { received = event; return false; }
        @Override public void releaseInputs() { resets++; }
    }

    @Test public void legacyEntryReceivesDownAndUpWithOriginalActionAndTime() {
        LegacyApp app = new LegacyApp();
        AppInputDispatch dispatch = new AppInputDispatch(app);
        assertTrue(dispatch.onInput(InputEvent.key("left", InputEvent.DOWN, "remote", 123)));
        assertEquals(1, app.downs); assertEquals(0, app.ups);
        assertEquals("left", app.action); assertEquals(123, app.time);
        assertFalse(dispatch.onInput(InputEvent.key("left", InputEvent.UP, "remote", 456)));
        assertEquals(1, app.downs); assertEquals(1, app.ups); assertEquals(456, app.time);
        dispatch.releaseInputs();
    }

    @Test public void legacyEntryIgnoresPhasesOtherThanDownAndUp() {
        LegacyApp app = new LegacyApp();
        assertFalse(new AppInputDispatch(app).onInput(InputEvent.key("left", 99, "remote", 0)));
        assertEquals(0, app.downs); assertEquals(0, app.ups);
    }

    @Test public void normalizedOverrideGetsExactEventAndFalseDoesNotFallThrough() {
        ModernApp app = new ModernApp();
        InputEvent event = new InputEvent("confirm", InputEvent.DOWN, "gamepad", 0, 0, 2, 123, 22, 4);
        AppInputDispatch dispatch = new AppInputDispatch(app);
        assertFalse(dispatch.onInput(event));
        assertSame(event, app.received); assertEquals(0, app.downs);
        dispatch.releaseInputs(); assertEquals(1, app.resets);
    }

    @Test public void callbacksInheritedFromAnAppBaseClassRemainAvailable() {
        ModernApp app = new ModernApp() { };
        AppInputDispatch dispatch = new AppInputDispatch(app);
        InputEvent event = InputEvent.key("right", InputEvent.UP, "keyboard", 0);
        dispatch.onInput(event); dispatch.releaseInputs();
        assertSame(event, app.received); assertEquals(1, app.resets);
    }

    @Test public void resetOverrideCanBeAddedWithoutNormalizedInput() {
        int[] resets = {0};
        LegacyApp app = new LegacyApp() {
            @Override public void releaseInputs() { resets[0]++; }
        };
        AppInputDispatch dispatch = new AppInputDispatch(app);
        assertTrue(dispatch.onInput(InputEvent.key("confirm", InputEvent.DOWN, "remote", 0)));
        dispatch.releaseInputs();
        assertEquals(1, app.downs); assertEquals(1, resets[0]);
    }

    @Test public void genuineLinkageErrorsInsideNewCallbacksAreNotTreatedAsLegacy() {
        AbstractMethodError failure = new AbstractMethodError("broken app dependency");
        ModernApp app = new ModernApp() {
            @Override public boolean onInput(InputEvent event) { throw failure; }
            @Override public void releaseInputs() { throw failure; }
        };
        AppInputDispatch dispatch = new AppInputDispatch(app);
        try {
            dispatch.onInput(InputEvent.key("confirm", InputEvent.DOWN, "remote", 0));
            fail("app error must reach the runtime failure boundary");
        } catch (AbstractMethodError expected) { assertSame(failure, expected); }
        try {
            dispatch.releaseInputs(); fail("reset error must reach the runtime failure boundary");
        } catch (AbstractMethodError expected) { assertSame(failure, expected); }
        assertEquals(0, app.downs);
    }

    @Test public void directPointerPreservesCoordinatesIdentityAndPhases() {
        ModernApp app = new ModernApp();
        AppInputDispatch dispatch = new AppInputDispatch(app);
        InputSpec spec = InputSpec.builder("test.rhythm").pointer("drag").build();
        for (InputEvent event : new InputEvent[]{
                new InputEvent("pointer.down", InputEvent.DOWN, "touch", 111.25f, 602.5f, 0, 10, 72, 2),
                new InputEvent("pointer.move", InputEvent.AXIS, "touch", 721.5f, 603, 0, 20, 72, 2),
                new InputEvent("pointer.up", InputEvent.UP, "touch", 722, 604, 0, 30, 72, 2)}) {
            dispatch.onPointer(spec, event);
            assertSame(event, app.received);
            assertEquals(72, app.received.deviceId);
            assertEquals(2, app.received.player);
        }
        assertEquals(0, app.downs);
        assertEquals(0, app.ups);
    }

    @Test public void pointerOptInRejectsInvalidEventsAndKeepsLegacyAppsOnButtons() {
        ModernApp app = new ModernApp();
        AppInputDispatch dispatch = new AppInputDispatch(app);
        InputSpec drag = InputSpec.builder("test.rhythm").pointer("drag").build();
        InputEvent valid = InputEvent.pointer("pointer.down", InputEvent.DOWN, "mouse", 20, 30, 10);
        assertFalse(dispatch.onPointer(InputSpec.builder("test.buttons").build(), valid));
        assertFalse(dispatch.onPointer(drag, InputEvent.key("confirm", InputEvent.DOWN, "remote", 0)));
        assertFalse(dispatch.onPointer(drag, InputEvent.pointer("pointer.move", InputEvent.AXIS, "touch", Float.NaN, 0, 0)));
        assertNull(app.received);
        LegacyApp old = new LegacyApp();
        assertFalse(new AppInputDispatch(old).onPointer(drag, valid));
        assertEquals(0, old.downs);
    }
}
