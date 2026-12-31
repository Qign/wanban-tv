package tv.wanban.core.input;

import android.view.KeyEvent;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;

/**
 * 键名解析与「设备键码 → 语义 token」解析（《交互协议》4.2 默认表 + 4.3 {@code keymap} 覆盖）。
 *
 * <p>Android 键码只在由本类与旧 {@code GameModule} 适配层内部出现；协议层用
 * {@link InputActions} 的字符串 token。旧 {@link ArcadeInput#map(int, int, boolean)}
 * 通过 {@link #legacyCode(InputSpec, String)} 把 token 翻回代表键码，保证 12 款内置玩法
 * 与既有单测零改动。
 */
public final class Keymap {
    private static final Map<InputSpec, Resolved> CACHE =
            Collections.synchronizedMap(new WeakHashMap<InputSpec, Resolved>());

    private Keymap() { }

    private static final class Resolved {
        final Map<Integer, String> keyboard = new HashMap<>();
        final Map<Integer, String> remote = new HashMap<>();
        final Map<Integer, String> gamepad = new HashMap<>();
        final Map<Integer, String> keyboardOverrides = new HashMap<>();
        final Map<Integer, String> remoteOverrides = new HashMap<>();
        final Map<Integer, String> gamepadOverrides = new HashMap<>();
    }

    private static Resolved resolved(InputSpec spec) {
        synchronized (CACHE) {
            Resolved cached = CACHE.get(spec);
            if (cached != null) return cached;
        }
        Resolved r = new Resolved();
        fillDefaults(r.keyboard, DeviceProfile.KEYBOARD);
        fillDefaults(r.remote, DeviceProfile.REMOTE);
        fillDefaults(r.gamepad, DeviceProfile.GAMEPAD);
        for (Map.Entry<String, List<String>> entry : spec.keymap().entrySet()) {
            String token = entry.getKey();
            for (String binding : entry.getValue()) {
                int colon = binding == null ? -1 : binding.indexOf(':');
                if (colon <= 0 || colon >= binding.length() - 1) continue;
                String device = binding.substring(0, colon).trim().toLowerCase();
                String key = binding.substring(colon + 1).trim().toLowerCase();
                int code = keyCode(key);
                if (code < 0) continue;
                /* 返回键与菜单键的物理键不可被 keymap 改绑给其它 token：back 恒为 cancel
                   （保证返回兜底入口稳定进大厅暂停），menu 恒为 menu（不绕过未声明不触发的规则）。 */
                if (code == KeyEvent.KEYCODE_BACK && !InputActions.CANCEL.equals(token)) continue;
                if (code == KeyEvent.KEYCODE_MENU && !InputActions.MENU.equals(token)) continue;
                Map<Integer, String> target;
                Map<Integer, String> overrides;
                if (DeviceProfile.KEYBOARD.equals(device)) {
                    target = r.keyboard; overrides = r.keyboardOverrides;
                } else if (DeviceProfile.REMOTE.equals(device)) {
                    target = r.remote; overrides = r.remoteOverrides;
                } else if (DeviceProfile.GAMEPAD.equals(device)) {
                    target = r.gamepad; overrides = r.gamepadOverrides;
                } else {
                    /* phone-pad / virtual-pad 在旧链路里沿用通用手柄键码。 */
                    if (!DeviceProfile.PHONE_PAD.equals(device) && !DeviceProfile.VIRTUAL_PAD.equals(device)) continue;
                    target = r.gamepad; overrides = r.gamepadOverrides;
                }
                target.put(code, token);
                overrides.put(code, token);
            }
        }
        synchronized (CACHE) { CACHE.put(spec, r); }
        return r;
    }

    private static void fillDefaults(Map<Integer, String> out, String device) {
        for (Map.Entry<String, String> e : DeviceProfile.defaults(device).entrySet()) {
            int code = keyCode(e.getKey());
            if (code >= 0) out.put(code, e.getValue());
        }
    }

    /** 解析某键码在某类设备上的语义 token；无映射返回 null。 */
    public static String tokenFor(InputSpec spec, int keyCode, boolean controller) {
        if (spec == null) return null;
        Resolved r = resolved(spec);
        if (controller) return r.gamepad.get(keyCode);
        /* 覆盖项优先于默认表，键盘覆盖优先于遥控覆盖（同一键在两张默认表里可能都有）。 */
        String token = r.keyboardOverrides.get(keyCode);
        if (token != null) return token;
        token = r.remoteOverrides.get(keyCode);
        if (token != null) return token;
        token = r.keyboard.get(keyCode);
        if (token != null) return token;
        return r.remote.get(keyCode);
    }

    /** Discovery uses the same resolved bindings as runtime, including key conflicts and reserved keys. */
    public static boolean supportsActions(InputSpec spec, String device) {
        if (spec == null) return false;
        Resolved bindings = resolved(spec);
        Map<Integer, String> keys = DeviceProfile.GAMEPAD.equals(device) ? bindings.gamepad
                : DeviceProfile.KEYBOARD.equals(device) ? bindings.keyboard : bindings.remote;
        return coversActions(spec, keys.values());
    }

    /** A phone/virtual pad can expose only its declared buttons, even when more physical bindings exist. */
    public static boolean supportsPadActions(InputSpec spec) {
        if (spec == null || !spec.padAuto() || spec.buttons().isEmpty()) return false;
        java.util.Set<String> reachable = new java.util.HashSet<>();
        for (String button : spec.buttons()) {
            if ("dpad".equals(button)) {
                for (String direction : new String[]{"dpad_up", "dpad_down", "dpad_left", "dpad_right"}) {
                    reachable.add(tokenFor(spec, keyCode(direction), true));
                }
            } else {
                String name = "back".equals(button) ? "back" : "button_" + button;
                reachable.add(tokenFor(spec, keyCode(name), true));
            }
        }
        return coversActions(spec, reachable);
    }

    private static boolean coversActions(InputSpec spec, java.util.Collection<String> reachable) {
        boolean buttonPath = false;
        for (String action : spec.actions()) {
            if (InputActions.isPointer(action)) continue;
            if (InputActions.CANCEL.equals(action) || InputActions.PAUSE.equals(action) || InputActions.MENU.equals(action)) continue;
            if (!reachable.contains(action)) return false;
            buttonPath = true;
        }
        return buttonPath;
    }

    /** 把语义 token 翻回旧 {@code GameModule} 能识别的代表键码（兼容适配器）。 */
    public static int legacyCode(InputSpec spec, String token) {
        if (token == null) return ArcadeInput.NONE;
        switch (token) {
            case InputActions.MOVE_UP: return KeyEvent.KEYCODE_DPAD_UP;
            case InputActions.MOVE_DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case InputActions.MOVE_LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            case InputActions.MOVE_RIGHT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case InputActions.CONFIRM: return KeyEvent.KEYCODE_DPAD_CENTER;
            case InputActions.SECONDARY:
                return spec != null && "space".equals(spec.secondaryKey())
                        ? KeyEvent.KEYCODE_SPACE : KeyEvent.KEYCODE_BUTTON_B;
            case InputActions.CANCEL: return KeyEvent.KEYCODE_BACK;
            case InputActions.PAUSE:
            case InputActions.MENU: return KeyEvent.KEYCODE_MENU;
            /* v0.5.2.2：标准手柄扩展键（X/Y/LB/RB/LT/RT）直接映射到标准键码。 */
            case InputActions.BUTTON_X: return KeyEvent.KEYCODE_BUTTON_X;
            case InputActions.BUTTON_Y: return KeyEvent.KEYCODE_BUTTON_Y;
            case InputActions.BUTTON_L1: return KeyEvent.KEYCODE_BUTTON_L1;
            case InputActions.BUTTON_R1: return KeyEvent.KEYCODE_BUTTON_R1;
            case InputActions.BUTTON_L2: return KeyEvent.KEYCODE_BUTTON_L2;
            case InputActions.BUTTON_R2: return KeyEvent.KEYCODE_BUTTON_R2;
            default: return ArcadeInput.NONE;
        }
    }

    /** 旧键码动作（方向/确认/返回/菜单）→ 语义 token，供旧 {@code repeats(int, int)} 使用。 */
    public static String legacyToken(int actionCode) {
        switch (actionCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return InputActions.MOVE_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return InputActions.MOVE_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return InputActions.MOVE_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return InputActions.MOVE_RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER: return InputActions.CONFIRM;
            case KeyEvent.KEYCODE_BACK: return InputActions.CANCEL;
            case KeyEvent.KEYCODE_MENU: return InputActions.PAUSE;
            default: return null;
        }
    }

    /** 键名（清单 {@code keymap} 用，如 {@code space}、{@code dpad_up}）→ Android 键码；未知返回 -1。 */
    public static int keyCode(String name) {
        if (name == null) return -1;
        switch (name) {
            case "dpad_up": return KeyEvent.KEYCODE_DPAD_UP;
            case "dpad_down": return KeyEvent.KEYCODE_DPAD_DOWN;
            case "dpad_left": return KeyEvent.KEYCODE_DPAD_LEFT;
            case "dpad_right": return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "dpad_center": return KeyEvent.KEYCODE_DPAD_CENTER;
            case "back": return KeyEvent.KEYCODE_BACK;
            case "menu": return KeyEvent.KEYCODE_MENU;
            case "button_a": return KeyEvent.KEYCODE_BUTTON_A;
            case "button_b": return KeyEvent.KEYCODE_BUTTON_B;
            case "button_x": return KeyEvent.KEYCODE_BUTTON_X;
            case "button_y": return KeyEvent.KEYCODE_BUTTON_Y;
            case "button_start": return KeyEvent.KEYCODE_BUTTON_START;
            case "button_select": return KeyEvent.KEYCODE_BUTTON_SELECT;
            case "button_l1": return KeyEvent.KEYCODE_BUTTON_L1;
            case "button_l2": return KeyEvent.KEYCODE_BUTTON_L2;
            case "button_r1": return KeyEvent.KEYCODE_BUTTON_R1;
            case "button_r2": return KeyEvent.KEYCODE_BUTTON_R2;
            case "button_thumbl": return KeyEvent.KEYCODE_BUTTON_THUMBL;
            case "button_thumbr": return KeyEvent.KEYCODE_BUTTON_THUMBR;
            case "w": return KeyEvent.KEYCODE_W;
            case "a": return KeyEvent.KEYCODE_A;
            case "s": return KeyEvent.KEYCODE_S;
            case "d": return KeyEvent.KEYCODE_D;
            case "j": return KeyEvent.KEYCODE_J;
            case "b": return KeyEvent.KEYCODE_B;
            case "m": return KeyEvent.KEYCODE_M;
            case "p": return KeyEvent.KEYCODE_P;
            case "enter": return KeyEvent.KEYCODE_ENTER;
            case "numpad_enter": return KeyEvent.KEYCODE_NUMPAD_ENTER;
            case "space": return KeyEvent.KEYCODE_SPACE;
            case "escape": return KeyEvent.KEYCODE_ESCAPE;
            default: return -1;
        }
    }

    /** Android 键码 → 键名；未知返回 null。 */
    public static String keyName(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return "dpad_up";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "dpad_down";
            case KeyEvent.KEYCODE_DPAD_LEFT: return "dpad_left";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "dpad_right";
            case KeyEvent.KEYCODE_DPAD_CENTER: return "dpad_center";
            case KeyEvent.KEYCODE_BACK: return "back";
            case KeyEvent.KEYCODE_MENU: return "menu";
            case KeyEvent.KEYCODE_BUTTON_A: return "button_a";
            case KeyEvent.KEYCODE_BUTTON_B: return "button_b";
            case KeyEvent.KEYCODE_BUTTON_X: return "button_x";
            case KeyEvent.KEYCODE_BUTTON_Y: return "button_y";
            case KeyEvent.KEYCODE_BUTTON_START: return "button_start";
            case KeyEvent.KEYCODE_BUTTON_SELECT: return "button_select";
            case KeyEvent.KEYCODE_BUTTON_L1: return "button_l1";
            case KeyEvent.KEYCODE_BUTTON_L2: return "button_l2";
            case KeyEvent.KEYCODE_BUTTON_R1: return "button_r1";
            case KeyEvent.KEYCODE_BUTTON_R2: return "button_r2";
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return "button_thumbl";
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return "button_thumbr";
            case KeyEvent.KEYCODE_W: return "w";
            case KeyEvent.KEYCODE_A: return "a";
            case KeyEvent.KEYCODE_S: return "s";
            case KeyEvent.KEYCODE_D: return "d";
            case KeyEvent.KEYCODE_J: return "j";
            case KeyEvent.KEYCODE_B: return "b";
            case KeyEvent.KEYCODE_M: return "m";
            case KeyEvent.KEYCODE_P: return "p";
            case KeyEvent.KEYCODE_ENTER: return "enter";
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return "numpad_enter";
            case KeyEvent.KEYCODE_SPACE: return "space";
            case KeyEvent.KEYCODE_ESCAPE: return "escape";
            default: return null;
        }
    }
}
