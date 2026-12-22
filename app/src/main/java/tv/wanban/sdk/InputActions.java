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
    /** 仅当声明了 pointer.mode != none 时派发。 */
    public static final String POINTER_MOVE = "pointer.move", POINTER_DOWN = "pointer.down",
            POINTER_UP = "pointer.up", POINTER_SCROLL = "pointer.scroll";

    public static final String[] MOVES = {MOVE_UP, MOVE_DOWN, MOVE_LEFT, MOVE_RIGHT};
    public static final String[] BUTTONS = {CONFIRM, SECONDARY, CANCEL, PAUSE, MENU};
    public static final String[] POINTERS = {POINTER_MOVE, POINTER_DOWN, POINTER_UP, POINTER_SCROLL};

    private InputActions() { }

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
