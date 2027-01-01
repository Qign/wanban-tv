package tv.wanban.service.apps;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import tv.wanban.sdk.GameApp;
import tv.wanban.sdk.InputEvent;
import tv.wanban.sdk.InputSpec;
import tv.wanban.sdk.InputActions;

/** Optional lifecycle callbacks must also work with independently compiled, old DEX files. */
final class AppInputDispatch {
    private final GameApp app;
    private final boolean inputCallback;
    private final boolean resetCallback;

    AppInputDispatch(GameApp app) {
        this.app = app;
        inputCallback = implementsCallback(app.getClass(), "onInput", InputEvent.class);
        resetCallback = implementsCallback(app.getClass(), "releaseInputs");
    }

    private static boolean implementsCallback(Class<?> type, String name, Class<?>... parameters) {
        try {
            Method method = type.getMethod(name, parameters);
            // With minSdk 23, D8 moves GameApp defaults into a companion class. Old
            // WBA entries have no generated forwarding methods and see abstract SDK
            // declarations instead. Never invoke those declarations on an old entry.
            return method.getDeclaringClass() != GameApp.class
                    && !Modifier.isAbstract(method.getModifiers());
        } catch (NoSuchMethodException absent) {
            return false;
        }
    }

    boolean onInput(InputEvent event) {
        if (inputCallback) return app.onInput(event);
        if (event.phase == InputEvent.DOWN) return app.onKeyDown(event.action, event.timeMs);
        if (event.phase == InputEvent.UP) return app.onKeyUp(event.action, event.timeMs);
        return false;
    }

    /** Coordinates remain in the same 1280 x 720 space used by draw(). */
    boolean onPointer(InputSpec spec, InputEvent event) {
        if (!inputCallback || spec == null || !spec.pointer().needsPointer()
                || event == null || !InputActions.isPointer(event.action)
                || !Float.isFinite(event.x) || !Float.isFinite(event.y)) return false;
        return app.onInput(event);
    }

    void releaseInputs() {
        if (resetCallback) app.releaseInputs();
    }
}
