package tv.wanban.core.input;

import android.view.InputDevice;
import android.view.KeyEvent;

/**
 * A5.1: key diagnostics and the "three-line menu key" aliases.
 *
 * <p>The v0.2.3 report was "华为遥控器的三条横线键仍不能识别". Rather than claim a fix,
 * the app now (a) treats every ContextMenu-ish key code as the same START alias the
 * menu key already maps to, and (b) keeps the last key event on screen so the actual
 * code / scanCode / device can be read off the TV. Pure formatting, no Android API
 * calls that a unit test cannot reach.
 */
public final class KeyDiagnostics {
    /** Keys whose semantic is "menu" on some remote/box. */
    public static boolean isMenuAlias(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SETTINGS:
            case KeyEvent.KEYCODE_TV_CONTENTS_MENU:
            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU:
            case KeyEvent.KEYCODE_BUTTON_MODE:
                return true;
            default:
                return false;
        }
    }

    /** Readable name for the codes this app cares about. */
    public static String name(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_MENU: return "MENU";
            case KeyEvent.KEYCODE_SETTINGS: return "SETTINGS";
            case KeyEvent.KEYCODE_TV_CONTENTS_MENU: return "TV_CONTENTS_MENU";
            case KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU: return "TV_MEDIA_CONTEXT_MENU";
            case KeyEvent.KEYCODE_BUTTON_MODE: return "BUTTON_MODE";
            case KeyEvent.KEYCODE_BUTTON_START: return "BUTTON_START";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "BUTTON_SELECT";
            case KeyEvent.KEYCODE_DPAD_CENTER: return "DPAD_CENTER";
            case KeyEvent.KEYCODE_DPAD_UP: return "DPAD_UP";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "DPAD_DOWN";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "DPAD_LEFT";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "DPAD_RIGHT";
            case KeyEvent.KEYCODE_BACK: return "BACK";
            case KeyEvent.KEYCODE_HOME: return "HOME";
            case KeyEvent.KEYCODE_VOLUME_UP: return "VOLUME_UP";
            case KeyEvent.KEYCODE_VOLUME_DOWN: return "VOLUME_DOWN";
            case KeyEvent.KEYCODE_POWER: return "POWER";
            case KeyEvent.KEYCODE_INFO: return "INFO";
            case KeyEvent.KEYCODE_HELP: return "HELP";
            case KeyEvent.KEYCODE_ASSIST: return "ASSIST";
            case KeyEvent.KEYCODE_SEARCH: return "SEARCH";
            default: return "KEY_" + keyCode;
        }
    }

    static String actionName(int action) {
        if (action == KeyEvent.ACTION_DOWN) return "DOWN";
        if (action == KeyEvent.ACTION_UP) return "UP";
        return "ACT" + action;
    }

    /**
     * One diagnostic line, e.g.
     * {@code KEY_82 MENU scan=238 DOWN src=DPAD · 华为遥控器 · 菜单别名}.
     *
     * @param deviceName may be null; {@code source} comes from {@link InputDevice#getSources()}
     */
    public static String describe(int keyCode, int scanCode, int action, int source, String deviceName) {
        StringBuilder out = new StringBuilder();
        out.append("KEY ").append(keyCode).append(' ').append(name(keyCode));
        out.append(" scan=").append(scanCode).append(' ').append(actionName(action));
        out.append(" src=").append(sourceName(source));
        if (deviceName != null && !deviceName.isEmpty()) out.append(" · ").append(deviceName);
        if (isMenuAlias(keyCode)) out.append(" · 菜单别名");
        return out.toString();
    }

    static String sourceName(int source) {
        if ((source & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) return "DPAD";
        if ((source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) return "GAMEPAD";
        if ((source & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD) return "KEYBOARD";
        if ((source & InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) return "TOUCH";
        return "src" + source;
    }

    private static String last = "";
    private static int swallowCount;

    /** Remembers the latest event so the hall can display it. */
    public static void remember(String text) {
        last = text == null ? "" : text;
    }

    static String last() { return last; }

    /** How many times the fallback delivered a menu key the activity had dropped. */
    static int swallowed() { return swallowCount; }

    public static void countSwallow() { swallowCount++; }
}
