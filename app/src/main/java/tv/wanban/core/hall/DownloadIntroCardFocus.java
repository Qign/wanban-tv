package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 市场卡片「下载介绍卡」的 {@link FocusModel} 适配器（交互协议步骤 2）。
 *
 * <p>按钮组按当前下载状态派生，复用 {@link DownloadIntroCard} 既有状态机与命中几何；
 * 左右键与指针悬停切换焦点，激活后把 {@code ACT_*} 结果交回宿主执行。
 */
public final class DownloadIntroCardFocus implements FocusModel {
    public interface Host {
        void activateAction(int action);
        void dismiss();
        void changed();
    }

    private final DownloadIntroCard intro;
    private final Host host;

    public DownloadIntroCardFocus(DownloadIntroCard intro, Host host) {
        this.intro = intro;
        this.host = host;
    }

    @Override public int count() { return intro.visible() ? intro.actionCount() : 0; }

    @Override public int focus() { return intro.visible() ? intro.focused() : -1; }

    @Override public void focus(int index) {
        if (!intro.visible() || index < 0 || index >= intro.actionCount()) return;
        if (intro.focused() == index) return;
        intro.focus(index);
        host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        if (!intro.visible()) return false;
        int before = intro.focused();
        if (dx < 0) intro.moveLeft();
        else if (dx > 0) intro.moveRight();
        if (intro.focused() == before) return false;
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if (!intro.visible() || index < 0 || index >= intro.actionCount()) return false;
        if (intro.focused() != index) intro.focus(index);
        host.activateAction(intro.activate());
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) {
        return intro.visible() ? intro.buttonAt(x, y) : -1;
    }

    @Override public boolean back() {
        if (!intro.visible()) return false;
        host.dismiss();
        return true;
    }
}
