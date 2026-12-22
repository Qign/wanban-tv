package tv.wanban.apps.builtin;

import android.graphics.Canvas;
import tv.wanban.sdk.GameModule;

/** Adapts one {@link RemoteMiniGames} game to the module contract. */
public final class RemoteGameModule implements GameModule {
    private final RemoteMiniGames games = new RemoteMiniGames();
    private final int gameId;

    RemoteGameModule(int gameId) { this.gameId = gameId; }

    @Override public void start(long now) { games.start(gameId, now); }

    @Override public void draw(Canvas canvas, long now) { games.draw(canvas, gameId, now); }

    @Override public boolean onKeyDown(int action, long now) {
        return games.onKeyDown(gameId, action, now);
    }

    @Override public boolean onKeyUp(int action, long now) {
        return games.onKeyUp(gameId, action, now);
    }

    @Override public void pause(long now) { games.pause(now); }

    @Override public void resume(long now) { games.resume(now); }

    @Override public boolean isPaused() { return games.isPaused(); }

    @Override public void releaseInputs() { games.releaseInputs(); }

    @Override public void setMovement(float x, float y) { games.setMovement(x, y); }

    @Override public void stop() { games.releaseInputs(); }
}
