package tv.wanban.sdk;

/**
 * 语义动作词表（交互协议 v1，2026-12-22 拍板：独立字符串 token）。
 *
 * <p>协议层只认这些 token，Android {@code KeyEvent} 键码只留在旧 {@code GameModule}
 * 适配器内部。清单 {@code input.actions}、DEX 小应用、Web 配置共用同一份词表。
 */
public final class InputActions {
    public static final String MOVE_UP = "move.up", MOVE_DOWN = "move.down",
            MOVE_LEFT = "move.left", MOVE_RIGHT = "move.right";
    public static final String CONFIRM = "confirm", SECONDARY = "secondary",
            CANCEL = "cancel", PAUSE = "pause", MENU = "menu";
    /** v0.5.2.2：标准手柄扩展键（X / Y / LB / RB / LT / RT）；声明了才画对应虚拟键。 */
    public static final String BUTTON_X = "button.x", BUTTON_Y = "button.y",
            BUTTON_L1 = "button.l1", BUTTON_R1 = "button.r1",
            BUTTON_L2 = "button.l2", BUTTON_R2 = "button.r2";
    /** v0.5.2.2：虚拟手柄按键集合词表（与 {@code input.buttons} / pad-layout 元素 id 同名）。 */
    public static final String[] PAD_KEYS = {
            "dpad", "a", "b", "x", "y", "l1", "r1", "l2", "r2", "start", "select", "back"
    };
    /** 仅当声明了 pointer.mode != none 时派发。 */
    public static final String POINTER_MOVE = "pointer.move", POINTER_DOWN = "pointer.down",
            POINTER_UP = "pointer.up", POINTER_SCROLL = "pointer.scroll";

    public static final String[] MOVES = {MOVE_UP, MOVE_DOWN, MOVE_LEFT, MOVE_RIGHT};
    public static final String[] BUTTONS = {CONFIRM, SECONDARY, CANCEL, PAUSE, MENU,
            BUTTON_X, BUTTON_Y, BUTTON_L1, BUTTON_R1, BUTTON_L2, BUTTON_R2};
    public static final String[] POINTERS = {POINTER_MOVE, POINTER_DOWN, POINTER_UP, POINTER_SCROLL};

    private InputActions() { }

    /** 是否是合法的虚拟手柄按键名（dpad/a/b/x/y/l1/r1/l2/r2/start/select/back）。 */
    public static boolean isPadKey(String name) {
        if (name == null) return false;
        for (String key : PAD_KEYS) if (key.equals(name)) return true;
        return false;
    }

    public static boolean isMove(String token) {
        return MOVE_UP.equals(token) || MOVE_DOWN.equals(token)
                || MOVE_LEFT.equals(token) || MOVE_RIGHT.equals(token);
    }

    public static boolean isPointer(String token) {
        return POINTER_MOVE.equals(token) || POINTER_DOWN.equals(token)
                || POINTER_UP.equals(token) || POINTER_SCROLL.equals(token);
    }

    public static boolean isKnown(String token) {
        if (token == null) return false;
        for (String move : MOVES) if (move.equals(token)) return true;
        for (String button : BUTTONS) if (button.equals(token)) return true;
        for (String pointer : POINTERS) if (pointer.equals(token)) return true;
        return false;
    }
}
