package tv.wanban.sdk;

import android.graphics.Canvas;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.input.ArcadeInput;

/**
 * Lifecycle contract a game module has to honour.
 *
 * <p>Actions handed to {@link #onKeyDown(int, long)} are already normalised by
 * {@link ArcadeInput}, so a module never looks at raw key codes. Dispatch is
 * still done by {@code ArcadeView} in this version; the L2 engine plugs in
 * through {@link GameRegistry#register(String, GameRegistry.Factory)}.
 */
public interface GameModule {
    void start(long now);

    void draw(Canvas canvas, long now);

    boolean onKeyDown(int action, long now);

    boolean onKeyUp(int action, long now);

    void pause(long now);

    void resume(long now);

    boolean isPaused();

    void releaseInputs();

    void setMovement(float x, float y);

    void stop();
}
