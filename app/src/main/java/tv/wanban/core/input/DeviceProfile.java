package tv.wanban.core.input;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import tv.wanban.sdk.InputActions;

/**
 * 设备默认映射表与统一阈值/节奏（《交互协议》4.2、第六章）。
 *
 * <p>表内是默认值，应用可在 {@code input.keymap} 里覆盖个别动作；所有设备共用同一套
 * 摇杆阈值、连发节奏与长按判定，不散落在 View 或各游戏里。
 */
public final class DeviceProfile {
    public static final String REMOTE = "remote", KEYBOARD = "keyboard", GAMEPAD = "gamepad",
            PHONE_PAD = "phone-pad", VIRTUAL_PAD = "virtual-pad", TOUCH = "touch", MOUSE = "mouse";

    /** 摇杆 → 方向的统一阈值。 */
    public static final float STICK_THRESHOLD = 0.45f;
    /** 摇杆死区下限（与 GamepadInput 既有行为一致）。 */
    public static final float DEFAULT_STICK_FLAT = 0.15f;
    /** move.* 自动连发节奏（当前实现 140 ms，只在一处维护）。 */
    public static final long REPEAT_INTERVAL_MS = 140L;
    /** 卡片长按弹详情。 */
    public static final long CARD_HOLD_MS = 500L;
    /** START 长按弹暂停面板。 */
    public static final long START_LONG_PRESS_MS = 500L;

    private static final Map<String, String> KEYBOARD_DEFAULTS;
    private static final Map<String, String> REMOTE_DEFAULTS;
    private static final Map<String, String> GAMEPAD_DEFAULTS;

    static {
        Map<String, String> keyboard = new HashMap<>();
        keyboard.put("dpad_up", InputActions.MOVE_UP);
        keyboard.put("dpad_down", InputActions.MOVE_DOWN);
        keyboard.put("dpad_left", InputActions.MOVE_LEFT);
        keyboard.put("dpad_right", InputActions.MOVE_RIGHT);
        keyboard.put("w", InputActions.MOVE_UP);
        keyboard.put("s", InputActions.MOVE_DOWN);
        keyboard.put("a", InputActions.MOVE_LEFT);
        keyboard.put("d", InputActions.MOVE_RIGHT);
        keyboard.put("enter", InputActions.CONFIRM);
        keyboard.put("numpad_enter", InputActions.CONFIRM);
        keyboard.put("space", InputActions.CONFIRM);
        keyboard.put("escape", InputActions.CANCEL);
        keyboard.put("p", InputActions.PAUSE);
        keyboard.put("m", InputActions.MENU);
        KEYBOARD_DEFAULTS = Collections.unmodifiableMap(keyboard);

        Map<String, String> remote = new HashMap<>();
        remote.put("dpad_up", InputActions.MOVE_UP);
        remote.put("dpad_down", InputActions.MOVE_DOWN);
        remote.put("dpad_left", InputActions.MOVE_LEFT);
        remote.put("dpad_right", InputActions.MOVE_RIGHT);
        remote.put("dpad_center", InputActions.CONFIRM);
        remote.put("back", InputActions.CANCEL);
        remote.put("menu", InputActions.PAUSE);
        remote.put("button_a", InputActions.CONFIRM);
        remote.put("button_b", InputActions.CANCEL);
        remote.put("button_start", InputActions.PAUSE);
        remote.put("button_select", InputActions.CANCEL);
        REMOTE_DEFAULTS = Collections.unmodifiableMap(remote);

        Map<String, String> gamepad = new HashMap<>();
        gamepad.put("dpad_up", InputActions.MOVE_UP);
        gamepad.put("dpad_down", InputActions.MOVE_DOWN);
        gamepad.put("dpad_left", InputActions.MOVE_LEFT);
        gamepad.put("dpad_right", InputActions.MOVE_RIGHT);
        gamepad.put("dpad_center", InputActions.CONFIRM);
        gamepad.put("button_a", InputActions.CONFIRM);
        gamepad.put("button_b", InputActions.CANCEL);
        gamepad.put("button_start", InputActions.PAUSE);
        gamepad.put("button_x", InputActions.MENU);
        gamepad.put("button_select", InputActions.CANCEL);
        gamepad.put("menu", InputActions.PAUSE);
        gamepad.put("back", InputActions.CANCEL);
        GAMEPAD_DEFAULTS = Collections.unmodifiableMap(gamepad);
    }

    private DeviceProfile() { }

    /** 某类设备的默认「键名 → 语义动作」表；未知设备返回空表。 */
    public static Map<String, String> defaults(String device) {
        if (KEYBOARD.equals(device)) return KEYBOARD_DEFAULTS;
        if (REMOTE.equals(device)) return REMOTE_DEFAULTS;
        if (GAMEPAD.equals(device)) return GAMEPAD_DEFAULTS;
        return Collections.emptyMap();
    }
}
