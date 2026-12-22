package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 暂停面板的 {@link FocusModel} 适配器（交互协议步骤 2）。
 *
 * <p>复用 {@link PauseDialog} 既有的九宫格焦点/几何/动作函数，把遥控器、键盘、手柄、触屏、
 * 鼠标统一收口到 NAV / ACTIVATE / POINTER / BACK 四个界面动词。
 */
public final class PauseDialogFocus implements FocusModel {
    public interface Host {
        /** 激活指定格（实现方按 {@link PauseDialog#RESULT_*} 执行面板动作）。 */
        void activateItem(int cell);

        /** 返回键：关闭面板继续游戏。 */
        void dismiss();

        /** 焦点或状态变化，需要重绘。 */
        void changed();
    }

    private final PauseDialog dialog;
    private final Host host;

    public PauseDialogFocus(PauseDialog dialog, Host host) {
        this.dialog = dialog;
        this.host = host;
    }

    @Override public int count() { return PauseDialog.CELLS; }

    @Override public int focus() { return dialog.visible() ? dialog.selected() : -1; }

    @Override public void focus(int index) {
        if (!dialog.visible() || index < 0 || index >= PauseDialog.CELLS) return;
        if (!dialog.cellEnabled(index) || dialog.selected() == index) return;
        dialog.select(index);
        host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        if (!dialog.visible()) return false;
        int before = dialog.selected();
        dialog.move(dx, dy);
        if (dialog.selected() == before) return false;
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if (!dialog.visible() || index < 0 || index >= PauseDialog.CELLS) return false;
        if (!dialog.cellEnabled(index)) return false;
        if (dialog.selected() != index) dialog.select(index);
        host.activateItem(index);
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) {
        return dialog.visible() ? dialog.itemAt(x, y) : -1;
    }

    @Override public boolean back() {
        if (!dialog.visible()) return false;
        host.dismiss();
        return true;
    }
}
