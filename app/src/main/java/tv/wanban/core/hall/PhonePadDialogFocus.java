package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;
import tv.wanban.service.pad.PhonePadDialog;

/**
 * 手机手柄扫码浮层的 {@link FocusModel} 适配器（交互协议步骤 2）。
 *
 * <p>浮层按 v0.3.0.5 只做展示、没有可操作项：任意按键 / 触摸不触发业务，返回键收起浮层。
 */
public final class PhonePadDialogFocus implements FocusModel {
    public interface Host {
        /** 返回键：隐藏浮层（服务与连接保持）。 */
        void dismiss();
    }

    private final PhonePadDialog dialog;
    private final Host host;

    public PhonePadDialogFocus(PhonePadDialog dialog, Host host) {
        this.dialog = dialog;
        this.host = host;
    }

    @Override public int count() { return 0; }

    @Override public int focus() { return -1; }

    @Override public void focus(int index) { }

    @Override public boolean move(int dx, int dy) { return false; }

    @Override public boolean activate(int index) { return false; }

    @Override public int hit(float x, float y) { return -1; }

    @Override public boolean back() {
        if (dialog == null || !dialog.visible()) return false;
        host.dismiss();
        return true;
    }
}
