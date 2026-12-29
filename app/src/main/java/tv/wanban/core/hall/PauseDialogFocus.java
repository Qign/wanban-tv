package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 暂停面板的 {@link FocusModel} 适配器（交互协议步骤 2；v0.5.5.1 扩到音乐横条槽位）。
 *
 * <p>九宫格 0..8 与音乐横条五键 9..13 统一收口到 NAV / ACTIVATE / POINTER / BACK 四个界面动词。
 * 暂停面板的音乐条只在当前歌单内切上一首 / 下一首，不切歌单（切歌单在大厅顶栏音乐面板）。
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

    @Override public int count() {
        return PauseDialog.CELLS + (dialog.musicAvailable() ? MusicBar.ACTION_COUNT : 0);
    }

    @Override public int focus() { return dialog.visible() ? dialog.selected() : -1; }

    @Override public void focus(int index) {
        if (!dialog.visible() || index < 0 || index >= count()) return;
        if (index >= PauseDialog.MUSIC_BASE) {
            int action = index - PauseDialog.MUSIC_BASE;
            if (!dialog.musicBarFocused() || dialog.selected() != index) dialog.setMusicButtonFocus(action);
        } else if (!dialog.cellEnabled(index) || dialog.selected() == index) {
            return;
        } else {
            if (dialog.musicBarFocused()) dialog.leaveMusicBar();
            dialog.select(index);
        }
        host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        if (!dialog.visible()) return false;
        int before = dialog.selected();
        if (dialog.musicBarFocused()) {
            if (dy < 0) dialog.leaveMusicBar();
            else if (dx != 0) {
                int next = before - PauseDialog.MUSIC_BASE;
                for (int step = 0; step < MusicBar.ACTION_COUNT; step++) {
                    next += dx;
                    if (next < 0 || next >= MusicBar.ACTION_COUNT) break;
                    if (dialog.musicBar().actionEnabled(next)) {
                        dialog.setMusicButtonFocus(next);
                        break;
                    }
                }
            }
        } else {
            dialog.move(dx, dy);
            /* v0.5.5.6：九宫格内下方同列已无可用格（当场在底行，或正下方是占位格 / 不可用格），
             * 只要下方还有音乐条就直接穿透过去，不再卡在空格上。 */
            if (dialog.selected() == before && dy > 0 && dialog.musicAvailable()) {
                dialog.enterMusicBar();
            }
        }
        if (dialog.selected() == before) return false;
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if (!dialog.visible() || index < 0 || index >= count()) return false;
        if (index >= PauseDialog.MUSIC_BASE) {
            if (!dialog.musicBar().actionEnabled(index - PauseDialog.MUSIC_BASE)) return false;
            if (dialog.selected() != index) dialog.setMusicButtonFocus(index - PauseDialog.MUSIC_BASE);
        } else {
            if (!dialog.cellEnabled(index)) return false;
            if (dialog.musicBarFocused()) dialog.leaveMusicBar();
            if (dialog.selected() != index) dialog.select(index);
        }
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
