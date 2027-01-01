package tv.wanban.sdk;

/**
 * 交给应用 / 框架的已归一化输入事件：不含原始键码，来源只作标记。
 *
 * <p>字段与《交互协议》4.5 冻结一致；旧 {@code GameModule} 走适配器，不需要改签名。
 */
public final class InputEvent {
    public static final int DOWN = 0, UP = 1, AXIS = 2;

    /** Connection-local ID, or Integer.MIN_VALUE for unspecified source. */
    public final int deviceId;
    /** P1..P4, or 0 if unbound/unavailable. */
    public final int player;
    public final String action;      // 语义 token，见 InputActions
    public final int phase;          // DOWN / UP / AXIS
    public final String source;      // remote / keyboard / gamepad / phone-pad / virtual-pad / touch / mouse
    public final float x, y;         // 设计坐标（pointer.* 与 move 轴）；SCROLL 时 y 为滚动量
    public final int repeat;         // 语义层连发计数（confirm / secondary 恒为 0）
    public final long timeMs;        // 单调时钟

    public InputEvent(String action, int phase, String source, float x, float y, int repeat, long timeMs) {
        this(action, phase, source, x, y, repeat, timeMs, Integer.MIN_VALUE, 0);
    }

    public InputEvent(String action, int phase, String source, float x, float y, int repeat,
                      long timeMs, int deviceId, int player) {
        this.deviceId = deviceId; this.player = player;
        this.action = action == null ? "" : action;
        this.phase = phase;
        this.source = source == null ? "" : source;
        this.x = x;
        this.y = y;
        this.repeat = repeat;
        this.timeMs = timeMs;
    }

    public static InputEvent key(String action, int phase, String source, long timeMs) {
        return new InputEvent(action, phase, source, 0f, 0f, 0, timeMs);
    }

    public static InputEvent key(String action, int phase, String source, int repeat, long timeMs) {
        return new InputEvent(action, phase, source, 0f, 0f, repeat, timeMs);
    }

    public static InputEvent pointer(String action, int phase, String source, float x, float y, long timeMs) {
        return new InputEvent(action, phase, source, x, y, 0, timeMs);
    }

    public static InputEvent scroll(float dy, String source, long timeMs) {
        return new InputEvent(InputActions.POINTER_SCROLL, AXIS, source, 0f, dy, 0, timeMs);
    }

    public InputEvent withPhase(int phase) {
        return new InputEvent(action, phase, source, x, y, repeat, timeMs, deviceId, player);
    }

    @Override public String toString() {
        return "InputEvent{" + action + " phase=" + phase + " source=" + source
                + " x=" + x + " y=" + y + " repeat=" + repeat + " t=" + timeMs + "}";
    }
}
