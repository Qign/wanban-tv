package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 卡片详情弹窗的 {@link FocusModel} 适配器（交互协议步骤 2 的首个试点层）。
 *
 * <p>内部复用 {@link GameCardMenu} 既有的几何与动作函数（{@code count/index/move/activate/itemAt}），
 * 把按键与触摸两条重复分支收口成 NAV / ACTIVATE / POINTER / BACK 四个界面动词。
 */
public final class GameCardMenuFocus implements FocusModel {
    /** 宿主回调：结果处理、关闭、重绘都交回 ArcadeView，适配器本身不碰大厅业务。 */
    public interface Host {
        /** 激活后的结果（{@link GameCardMenu#RESULT_*}）与目标游戏 id。 */
        void activateResult(int result, String gameId);

        /** 请求关闭该层（返回键 / 点面板外）。 */
        void dismiss();

        /** 焦点或状态变化，需要重绘。 */
        void changed();
    }

    private final GameCardMenu menu;
    private final Host host;

    public GameCardMenuFocus(GameCardMenu menu, Host host) {
        this.menu = menu;
        this.host = host;
    }

    @Override public int count() { return menu.visible() ? menu.count() : 0; }

    @Override public int focus() { return menu.visible() ? menu.index() : -1; }

    @Override public void focus(int index) {
        if (!menu.visible() || index < 0 || index >= menu.count()) return;
        if (menu.index() == index) return;
        menu.select(index);
        host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        if (!menu.visible()) return false;
        int step = dx != 0 ? dx : dy;
        if (step == 0) return false;
        int before = menu.index();
        menu.move(step);
        if (menu.index() == before) return false;
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if (!menu.visible()) return false;
        if (index >= 0 && index < menu.count()) menu.select(index);
        String id = menu.gameId();
        int result = menu.activate();
        host.activateResult(result, id);
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) { return menu.itemAt(x, y); }

    @Override public boolean back() {
        if (!menu.visible()) return false;
        host.dismiss();
        return true;
    }
}
