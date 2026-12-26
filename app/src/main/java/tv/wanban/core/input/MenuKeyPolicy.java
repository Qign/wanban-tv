package tv.wanban.core.input;

import tv.wanban.sdk.InputActions;
import tv.wanban.sdk.InputSpec;

/**
 * 菜单键（{@code menu} token）的上下文裁决（纯 Java，供路由层与单测共用）。
 *
 * <p>规则（C-03 §4.1 / §6，2026-12-26 修订）：
 * <ul>
 *   <li>大厅：打开卡片详情（遥控器菜单键、键盘 M 一致）；</li>
 *   <li>游戏内手柄 X：按既定约定仅大厅生效，游戏内忽略；</li>
 *   <li>游戏内菜单键：声明了 {@code menu} 且宿主暂停面板未打开时交给应用；未声明或暂停面板开着一律
 *       无触发，<b>不再</b>弹大厅暂停面板（游戏内宿主暂停面板统一由返回键处理）。</li>
 * </ul>
 */
public final class MenuKeyPolicy {
    /** 大厅卡片详情。 */
    public static final int HALL_DETAIL = 1;
    /** 交给小应用（token = {@code menu}）。 */
    public static final int TO_APP = 2;
    /** 消费但不产生任何效果。 */
    public static final int IGNORE = 3;

    private MenuKeyPolicy() { }

    public static int resolve(InputSpec spec, boolean inMenu, boolean pauseVisible, boolean gamepadX) {
        if (inMenu) return HALL_DETAIL;
        if (gamepadX || pauseVisible) return IGNORE;
        return spec != null && spec.hasAction(InputActions.MENU) ? TO_APP : IGNORE;
    }
}
