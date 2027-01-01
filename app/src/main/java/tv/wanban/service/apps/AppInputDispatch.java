package tv.wanban.service.apps;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import tv.wanban.sdk.GameApp;
import tv.wanban.sdk.InputEvent;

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

    void releaseInputs() {
        if (resetCallback) app.releaseInputs();
    }
}
