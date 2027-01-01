package tv.wanban.arcade;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播节目单双栏焦点模型：左栏分组、右栏频道（v0.5.3.4）。
 *
 * <p>交互口径：左栏 ↑↓ 切分组，OK 或 → 进入右栏；右栏 ↑↓ 选频道，OK 确认换台，
 * ← 回到左栏；Back 由页面统一关闭。纯状态机、不依赖 Android，便于单测守门。
 */
final class LiveListNav {
    static final int PANE_LEFT = 0;
    static final int PANE_RIGHT = 1;

    private final List<String> groupNames = new ArrayList<String>();
    private final List<int[]> groupMembers = new ArrayList<int[]>();
    private int pane = PANE_LEFT;
    private int group = 0;
    private int row = 0;
    private int playing = -1;

    /** 重建分组数据（频道刷新后调用）；光标尽量留在原分组 / 原行，越界自动收敛。 */
    void setGroups(List<String> names, List<int[]> members, int playingIndex) {
        groupNames.clear();
        groupMembers.clear();
        if (names != null && members != null) {
            int n = Math.min(names.size(), members.size());
            for (int i = 0; i < n; i++) {
                groupNames.add(names.get(i) == null ? "" : names.get(i));
                int[] member = members.get(i);
                groupMembers.add(member == null ? new int[0] : member);
            }
        }
        playing = playingIndex;
        if (groupNames.isEmpty()) {
            pane = PANE_LEFT;
            group = 0;
            row = 0;
            return;
        }
        group = clamp(group, 0, groupNames.size() - 1);
        row = clamp(row, 0, size(group) - 1);
    }

    /** 打开节目单：焦点从左栏开始，光标对准正在播放的频道所在分组与行。 */
    void open(int playingIndex) {
        pane = PANE_LEFT;
        playing = playingIndex;
        syncToPlaying();
    }

    /** 把光标移到正在播放的频道（分组刷新后保持高亮当前台）。 */
    void syncToPlaying() {
        if (groupNames.isEmpty()) return;
        for (int g = 0; g < groupMembers.size(); g++) {
            int pos = indexOf(groupMembers.get(g), playing);
            if (pos >= 0) {
                group = g;
                row = pos;
                return;
            }
        }
    }

    int pane() {
        return pane;
    }

    int group() {
        return group;
    }

    int row() {
        return row;
    }

    int groupCount() {
        return groupNames.size();
    }

    String groupName(int groupPos) {
        return groupPos >= 0 && groupPos < groupNames.size() ? groupNames.get(groupPos) : "";
    }

    int groupSize(int groupPos) {
        return groupPos >= 0 && groupPos < groupMembers.size() ? groupMembers.get(groupPos).length : 0;
    }

    /** 指定分组里第 rowPos 个频道在总频道表里的下标；越界返回 -1。 */
    int channelIndex(int groupPos, int rowPos) {
        if (groupPos < 0 || groupPos >= groupMembers.size()) return -1;
        int[] members = groupMembers.get(groupPos);
        return rowPos >= 0 && rowPos < members.length ? members[rowPos] : -1;
    }

    int currentChannelIndex() {
        return channelIndex(group, row);
    }

    boolean pickGroup(int target) {
        if(target<0||target>=groupNames.size())return false;
        pane=PANE_LEFT;group=target;
        int current=indexOf(groupMembers.get(group),playing);row=current>=0?current:0;
        return true;
    }

    int pickChannel(int target) {
        if(target<0||target>=size(group))return -1;
        pane=PANE_RIGHT;row=target;return currentChannelIndex();
    }

    /** 上键：左栏切上一分组，右栏选上一频道。 */
    void up() {
        vertical(-1);
    }

    /** 下键：左栏切下一分组，右栏选下一频道。 */
    void down() {
        vertical(1);
    }

    private void vertical(int delta) {
        if (groupNames.isEmpty()) return;
        if (pane == PANE_LEFT) {
            int next = clamp(group + delta, 0, groupNames.size() - 1);
            if (next != group) {
                group = next;
                int pos = indexOf(groupMembers.get(group), playing);
                row = pos >= 0 ? pos : 0;
            }
        } else {
            row = clamp(row + delta, 0, size(group) - 1);
        }
    }

    /** 右键：左栏进入右栏；已在右栏则不动。 */
    void right() {
        if (pane == PANE_LEFT) pane = PANE_RIGHT;
    }

    /** 左键：右栏回到左栏；已在左栏则不动。 */
    void left() {
        if (pane == PANE_RIGHT) pane = PANE_LEFT;
    }

    /**
     * 确认键：焦点在左栏时只切到右栏、返回 -1（不换台）；
     * 焦点在右栏时返回当前高亮频道在总表里的下标（由页面执行换台）。
     */
    int confirm() {
        if (pane == PANE_LEFT) {
            pane = PANE_RIGHT;
            return -1;
        }
        return currentChannelIndex();
    }

    private int size(int groupPos) {
        return groupPos >= 0 && groupPos < groupMembers.size() ? groupMembers.get(groupPos).length : 0;
    }

    private static int indexOf(int[] values, int target) {
        if (values == null) return -1;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == target) return i;
        }
        return -1;
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) return min;
        return value < min ? min : (value > max ? max : value);
    }
}
