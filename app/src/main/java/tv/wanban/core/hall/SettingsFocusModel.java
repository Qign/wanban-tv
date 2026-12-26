package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;
import tv.wanban.core.settings.SettingsScreen;

/**
 * 设置页的 {@link FocusModel} 适配器（交互协议步骤 2）。
 *
 * <p>首页双栏（左分类 / 右设置行）与版本与更新子页的焦点几何都由 {@link SettingsScreen}
 * 提供；本类只把方向、确认、返回与命中测试转成对应调用，不另写一套页面逻辑。
 */
public final class SettingsFocusModel implements FocusModel {
    private final SettingsScreen screen;

    public SettingsFocusModel(SettingsScreen screen) {
        this.screen = screen;
    }

    @Override public int count() { return screen.itemCount(); }

    @Override public int focus() { return screen.itemFocus(); }

    @Override public void focus(int index) { screen.focusItem(index); }

    @Override public boolean move(int dx, int dy) { return screen.moveItem(dx, dy); }

    /** 0.5.2.8 反馈 6：手机滑动滚动「查看完整更新说明」弹窗（电脑 ↑↓ 仍走 moveItem）。 */
    @Override public boolean scroll(float dy) { return screen.scrollNotes(dy); }

    @Override public boolean activate(int index) { return screen.activateItem(index); }

    @Override public int hit(float x, float y) { return screen.hitItem(x, y); }

    @Override public boolean back() { return screen.handleBack(); }
}
