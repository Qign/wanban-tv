package tv.wanban.sdk;

/**
 * 小应用 / 内容的统一输入入口（DEX Runtime 走这个；旧 {@code GameModule} 由适配器转接）。
 *
 * <p>返回值表示应用是否消费了该事件；{@code cancel} 未消费时交宿主按回退策略处理。
 */
public interface InputTarget {
    boolean onInput(InputEvent event);
}
