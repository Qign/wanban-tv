package tv.wanban.core.input;

/**
 * 框架内每一层可交互界面（大厅页、设置页、暂停面板、卡片管理、退出确认、介绍卡、扫码浮层）
 * 实现这个模型（《交互协议》5.2）。
 *
 * <p>遥控器、键盘、手柄、手机手柄、触屏、鼠标统一经 {@link InputRouter} 翻译成
 * NAV / ACTIVATE / POINTER / BACK / SCROLL 五个动词后调用本接口；新页面只写一个
 * FocusModel，六种输入自动生效。
 */
public interface FocusModel {
    /** 可交互项数量。 */
    int count();

    /** 当前焦点下标；没有焦点时返回 -1。 */
    int focus();

    /** 设置焦点（指针悬停也走这里）。 */
    void focus(int index);

    /** NAV：按网格/自定义邻接移动焦点，返回焦点是否发生变化。 */
    boolean move(int dx, int dy);

    /** ACTIVATE：执行该项的主操作，返回是否消费。 */
    boolean activate(int index);

    /** 指针/触摸命中测试，-1 表示未命中。 */
    int hit(float x, float y);

    /** SCROLL：当前层可滚动内容滚动，返回是否消费。 */
    default boolean scroll(float dy) { return false; }

    /** BACK：层内先处理（如设置子页），返回是否已消费。 */
    default boolean back() { return false; }
}
