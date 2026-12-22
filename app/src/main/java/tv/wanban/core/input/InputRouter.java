package tv.wanban.core.input;

import tv.wanban.sdk.GameModule;
import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputEvent;
import tv.wanban.sdk.InputSpec;
import tv.wanban.sdk.InputTarget;

/**
 * 统一输入路由（《交互协议》第五章）：语义 token → 界面动词 → 当前最上层 {@link FocusModel}。
 *
 * <p>本类是步骤 1 的骨架：动词翻译与指针按下/抬起同目标判定已完整实现，供大厅各层
 * FocusModel 适配器逐层接入；旧 {@code ArcadeView} 的按键路径暂时仍走
 * {@link ArcadeInput}，数据来源已换成 {@link InputSpec} + {@link Keymap}。
 */
public final class InputRouter {
    public static final int VERB_NONE = 0, VERB_NAV = 1, VERB_ACTIVATE = 2,
            VERB_POINTER = 3, VERB_BACK = 4, VERB_SCROLL = 5;

    private int pressedIndex = -1;
    /** 按下时所在的层，抬起必须仍在同一层才算同一次点按。 */
    private FocusModel pressedModel;

    /** 清场：暂停 / 切后台 / 设备变化 / 指针取消。 */
    public void reset() { pressedIndex = -1; pressedModel = null; }

    /** 语义动作 → 界面动词。 */
    public static int verbOf(InputEvent event) {
        if (event == null) return VERB_NONE;
        return verbOf(event.action);
    }

    public static int verbOf(String action) {
        if (action == null) return VERB_NONE;
        if (InputActions.isMove(action)) return VERB_NAV;
        if (InputActions.CONFIRM.equals(action)) return VERB_ACTIVATE;
        if (InputActions.CANCEL.equals(action)) return VERB_BACK;
        if (InputActions.POINTER_SCROLL.equals(action)) return VERB_SCROLL;
        if (InputActions.isPointer(action)) return VERB_POINTER;
        return VERB_NONE;
    }

    /** 方向 token → {dx, dy}；非方向返回 null。 */
    public static int[] directionOf(String action) {
        if (InputActions.MOVE_UP.equals(action)) return new int[]{0, -1};
        if (InputActions.MOVE_DOWN.equals(action)) return new int[]{0, 1};
        if (InputActions.MOVE_LEFT.equals(action)) return new int[]{-1, 0};
        if (InputActions.MOVE_RIGHT.equals(action)) return new int[]{1, 0};
        return null;
    }

    /** 把语义事件路由到当前层模型；返回模型是否消费。 */
    public boolean route(InputEvent event, FocusModel top) {
        if (event == null || top == null) return false;
        switch (verbOf(event)) {
            case VERB_NAV: {
                if (event.phase == InputEvent.UP) return false;
                int[] d = directionOf(event.action);
                return d != null && top.move(d[0], d[1]);
            }
            case VERB_ACTIVATE:
                if (event.phase != InputEvent.DOWN) return false;
                return top.activate(top.focus());
            case VERB_BACK:
                if (event.phase != InputEvent.DOWN) return false;
                return top.back();
            case VERB_SCROLL:
                return top.scroll(event.y);
            case VERB_POINTER:
                return routePointer(event, top);
            default:
                return false;
        }
    }

    private boolean routePointer(InputEvent event, FocusModel top) {
        if (InputActions.POINTER_DOWN.equals(event.action)) {
            int hit = top.hit(event.x, event.y);
            pressedIndex = hit;
            pressedModel = top;
            if (hit >= 0) top.focus(hit);
            return hit >= 0;
        }
        if (InputActions.POINTER_MOVE.equals(event.action)) {
            int hit = top.hit(event.x, event.y);
            if (hit >= 0) top.focus(hit);
            return hit >= 0;
        }
        if (InputActions.POINTER_UP.equals(event.action)) {
            int hit = top.hit(event.x, event.y);
            int pressed = pressedIndex;
            boolean sameModel = pressedModel == top;
            pressedIndex = -1;
            pressedModel = null;
            if (sameModel && hit >= 0 && hit == pressed) return top.activate(hit);
            return false;
        }
        return false;
    }

    /** 把语义事件交给应用输入入口（DEX 小应用 / 适配后的旧模块）。 */
    public static boolean dispatch(InputEvent event, InputTarget target) {
        if (event == null || target == null) return false;
        if (event.phase != InputEvent.DOWN && event.phase != InputEvent.UP && event.phase != InputEvent.AXIS) {
            return false;
        }
        return target.onInput(event);
    }

    /** 旧 {@link GameModule} 兼容适配器：语义 token 翻回代表键码再调旧接口。 */
    public static final class LegacyModuleTarget implements InputTarget {
        private final InputSpec spec;
        private final GameModule module;

        public LegacyModuleTarget(InputSpec spec, GameModule module) {
            this.spec = spec;
            this.module = module;
        }

        @Override public boolean onInput(InputEvent event) {
            if (event == null || module == null) return false;
            int action = Keymap.legacyCode(spec, event.action);
            if (action == ArcadeInput.NONE) return false;
            if (event.phase == InputEvent.DOWN) return module.onKeyDown(action, event.timeMs);
            if (event.phase == InputEvent.UP) return module.onKeyUp(action, event.timeMs);
            return false;
        }
    }
}
