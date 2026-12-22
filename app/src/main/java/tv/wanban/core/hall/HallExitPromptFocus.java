package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 大厅退出确认框的 {@link FocusModel} 适配器（交互协议步骤 2）。
 *
 * <p>两项按钮「取消 / 退出」：左右与上下等价，焦点不环绕；返回键等同取消关闭。
 */
public final class HallExitPromptFocus implements FocusModel {
    public interface Host {
        void activateItem(int item);
        void dismiss();
        void changed();
    }

    private final HallExitPrompt prompt;
    private final Host host;

    public HallExitPromptFocus(HallExitPrompt prompt, Host host) {
        this.prompt = prompt;
        this.host = host;
    }

    @Override public int count() { return prompt.items(); }

    @Override public int focus() { return prompt.isVisible() ? prompt.selected() : -1; }

    @Override public void focus(int index) {
        if (!prompt.isVisible() || index < 0 || index >= prompt.items()) return;
        if (prompt.selected() == index) return;
        prompt.select(index);
        host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        if (!prompt.isVisible()) return false;
        int next = prompt.selected();
        if (dx < 0 || dy < 0) next = HallExitPrompt.ITEM_CANCEL;
        else if (dx > 0 || dy > 0) next = HallExitPrompt.ITEM_EXIT;
        if (next == prompt.selected()) return false;
        prompt.select(next);
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if (!prompt.isVisible() || index < 0 || index >= prompt.items()) return false;
        prompt.select(index);
        host.activateItem(index);
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) {
        return prompt.isVisible() ? prompt.itemAt(x, y) : -1;
    }

    @Override public boolean back() {
        if (!prompt.isVisible()) return false;
        host.dismiss();
        return true;
    }
}
