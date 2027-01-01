package tv.wanban.core.hall;
import tv.wanban.core.input.FocusModel;
/** Focus shared by host actions, app pages and the always-present music play entry. */
public final class PauseDialogFocus implements FocusModel {
    public interface Host {
        void activateItem(int cell);
        void dismiss();
        void changed();
    }
    private final PauseDialog dialog;
    private final Host host;
    public PauseDialogFocus(PauseDialog dialog, Host host) {
        this.dialog = dialog;
        this.host = host;
    }
    @Override public int count() {
        return dialog.count();
    }
    @Override public int focus() {
        return dialog.visible() ? dialog.selected() : -1;
    }
    @Override public void focus(int index) {
        if (!dialog.visible() || !dialog.cellEnabled(index)) return;
        dialog.select(index);
        host.changed();
    }
    @Override public boolean move(int dx, int dy) {
        if (!dialog.visible()) return false;
        int before = dialog.selected();
        dialog.move(dx, dy);
        if (before == dialog.selected()) return false;
        host.changed();
        return true;
    }
    @Override public boolean activate(int index) {
        if (!dialog.visible() || !dialog.cellEnabled(index)) return false;
        dialog.select(index);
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
