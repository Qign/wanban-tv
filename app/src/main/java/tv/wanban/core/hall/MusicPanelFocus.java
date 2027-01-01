package tv.wanban.core.hall;

import tv.wanban.core.input.FocusModel;

/**
 * 大厅音乐面板的 {@link FocusModel} 适配器（v0.5.5.5）。
 *
 * <p>索引空间：{@code 0..歌单数-1} 为当前源的歌单行（OK 切换并播放该歌单），
 * 其后是控制条五键（上一首 / 收藏 / 暂停播放 / 下一首 / 停止）。
 * 统一收口到 NAV / ACTIVATE / POINTER / BACK 四个界面动词；具体动作由 Host 落到 {@code MusicHub}。
 */
public final class MusicPanelFocus implements FocusModel {
    public interface Host {
        /** 执行控制条动作（参数为 {@link MusicBar#ACTION_*}）。 */
        void activateMusicAction(int action);

        /** 切换并播放某个歌单（索引为当前源的歌单下标）。 */
        void activatePlaylist(int index);

        /** 返回键：关闭面板。 */
        void dismissMusicPanel();

        /** 焦点或状态变化，需要重绘。 */
        void changed();

        default void activateSource(int index) { }
        default void activateTrack(int index) { }
        default void manageMusicSources() { }
    }

    private final MusicPanel panel;
    private final Host host;

    public MusicPanelFocus(MusicPanel panel, Host host) {
        this.panel = panel;
        this.host = host;
    }

    @Override public int count() {
        return panel.visible() ? panel.count() : 0;
    }

    @Override public int focus() { return panel.focusIndex(); }

    @Override public void focus(int index) {
        if (!panel.visible() || panel.focusIndex() == index) return;
        if (!panel.focusIndex(index)) return;
        host.changed();
    }

    @Override public boolean move(int dx, int dy) {
        if (!panel.visible()) return false;
        if (!panel.move(dx, dy)) return false;
        host.changed();
        return true;
    }

    @Override public boolean activate(int index) {
        if(!panel.visible()||index<0||index>panel.count())return false;
        if(index==panel.count())return back();
        if (index == panel.sourceButtonIndex()) { panel.showSources(); host.changed(); return true; }
        if (index == panel.manageButtonIndex()) { host.manageMusicSources(); return true; }
        int playlistCount = panel.rowCount();
        if (index < playlistCount) {
            if (!panel.focusIndex(index)) return false;
            int target = panel.activatePlaylist();
            if (target < 0) return false;
            if (panel.sourcesVisible()) host.activateSource(target);
            else if(panel.tracksVisible())host.activateTrack(target);
            else host.activatePlaylist(target);
            host.changed();
            return true;
        }
        int action = index - playlistCount;
        if (!panel.barActionEnabled(action)) return false;
        if (panel.focusIndex() != index) {
            if (!panel.focusIndex(index)) return false;
        }
        int fired = panel.activate();
        if (fired < 0) return false;
        host.activateMusicAction(fired);
        host.changed();
        return true;
    }

    @Override public int hit(float x, float y) {
        if (!panel.visible()) return -1;
        int special = panel.specialAt(x, y);
        if (special >= 0) return special;
        int playlist = panel.playlistAt(x, y);
        if (playlist >= 0) return playlist;
        int action = panel.buttonAt(x, y);
        return action >= 0 ? panel.rowCount() + action : -1;
    }

    @Override public boolean scroll(float dy){boolean changed=panel.scroll(dy);if(changed)host.changed();return changed;}

    @Override public boolean back() {
        if (!panel.visible()) return false;
        if (panel.backToPlaylists()) { host.changed(); return true; }
        host.dismissMusicPanel();
        return true;
    }
}
