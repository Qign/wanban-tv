package tv.wanban.sdk;

import android.graphics.Canvas;

/**
 * 小应用生命周期入口（SDK v1，见知识库 C-02）。
 *
 * <p>入口类必须 {@code public}、提供 {@code public (AppContext)} 构造（或 public 无参构造），
 * 并实现本接口。所有回调都在主线程调用；宿主对每个回调做 try-catch，任一回调抛出未捕获异常
 * 即永久停用该小应用。
 */
public interface GameApp {
    /** New hosts deliver normalized input here. Existing apps retain key callbacks. */
    default boolean onInput(InputEvent event) {
        if (event.phase == InputEvent.DOWN) return onKeyDown(event.action, event.timeMs);
        if (event.phase == InputEvent.UP) return onKeyUp(event.action, event.timeMs);
        return false;
    }
    /** Clear held state on pause, binding/device changes and loss of focus. */
    default void releaseInputs() { }

    void start(long now);

    void draw(Canvas canvas, long now);

    /** 语义动作 token，见 {@link InputActions}；返回 true 表示消费了该动作。 */
    boolean onKeyDown(String action, long now);

    boolean onKeyUp(String action, long now);

    void pause(long now);

    void resume(long now);

    void stop();
}
