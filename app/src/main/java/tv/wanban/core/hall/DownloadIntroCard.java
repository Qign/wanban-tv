package tv.wanban.core.hall;

/**
 * v0.2.5.1: 市场卡片的「下载介绍卡」——四态状态机。
 *
 * <p>未下载 / 下载中 / 就绪 / 失败 / 可更新 各给一组动作，动作顺序即按钮顺序，焦点只在这组动作里走：
 * <ul>
 *   <li>未下载：下载 · 收藏 · 关闭</li>
 *   <li>下载中：取消下载 · 后台下载 · 关闭</li>
 *   <li>就绪：进入游戏 · 收藏 · 关闭</li>
 *   <li>失败：重试 · 收藏 · 关闭</li>
 *   <li>可更新：立即更新 · 进入游戏 · 收藏 · 关闭（旧版仍可玩，更新保留存档）</li>
 * </ul>
 * 纯逻辑，不依赖 Android 类型，方便单测；绘制与按键由 {@link ArcadeView} 转发。
 */
public final class DownloadIntroCard {
    static final int ACT_DOWNLOAD = 0, ACT_CANCEL = 1, ACT_BACKGROUND = 2, ACT_ENTER = 3,
            ACT_RETRY = 4, ACT_FAVORITE = 5, ACT_CLOSE = 6, ACT_UPDATE = 7, ACT_NONE = -1;

    static final float BUTTON_Y = 470f, BUTTON_H = 64f, BUTTON_SPAN = 560f, BUTTON_LEFT = 300f;

    private static final int[] ACTIONS_MISSING = {ACT_DOWNLOAD, ACT_FAVORITE, ACT_CLOSE};
    private static final int[] ACTIONS_DOWNLOADING = {ACT_CANCEL, ACT_BACKGROUND, ACT_CLOSE};
    private static final int[] ACTIONS_READY = {ACT_ENTER, ACT_FAVORITE, ACT_CLOSE};
    private static final int[] ACTIONS_FAILED = {ACT_RETRY, ACT_FAVORITE, ACT_CLOSE};
    private static final int[] ACTIONS_UPDATABLE = {ACT_UPDATE, ACT_ENTER, ACT_FAVORITE, ACT_CLOSE};

    private String gameId;
    private int state = HallCardText.MISSING;
    private int percent;
    private int index;
    private String error = "";

    void open(String id, int nextState) {
        gameId = id;
        state = normalize(nextState);
        percent = 0;
        error = "";
        index = 0;
    }

    void close() {
        gameId = null;
        state = HallCardText.MISSING;
        percent = 0;
        error = "";
        index = 0;
    }

    boolean visible() { return gameId != null && !gameId.isEmpty(); }

    String gameId() { return gameId; }

    int state() { return state; }

    int percent() { return percent; }

    String error() { return error; }

    /** 下载/状态回调刷新：百分比收敛到 0..99，焦点越界时回落到最后一个按钮。 */
    void sync(int nextState, int nextPercent, String nextError) {
        state = normalize(nextState);
        percent = Math.max(0, Math.min(100, nextPercent));
        error = nextError == null ? "" : nextError;
        int count = actionCount();
        if (count == 0) index = 0;
        else if (index >= count) index = count - 1;
    }

    static int[] actionsFor(int state) {
        switch (normalize(state)) {
            case HallCardText.DOWNLOADING: return ACTIONS_DOWNLOADING.clone();
            case HallCardText.READY: return ACTIONS_READY.clone();
            case HallCardText.FAILED: return ACTIONS_FAILED.clone();
            case HallCardText.UPDATABLE: return ACTIONS_UPDATABLE.clone();
            default: return ACTIONS_MISSING.clone();
        }
    }

    int[] actions() { return actionsFor(state); }

    int actionCount() { return actions().length; }

    int focused() {
        int count = actionCount();
        if (count == 0) return -1;
        return Math.max(0, Math.min(count - 1, index));
    }

    int focusedAction() {
        int slot = focused();
        return slot < 0 ? ACT_NONE : actions()[slot];
    }

    void moveLeft() { if (index > 0) index--; }

    void moveRight() { if (index + 1 < actionCount()) index++; }

    void focus(int slot) { if (slot >= 0 && slot < actionCount()) index = slot; }

    /** OK 键：返回当前焦点动作，由调用方执行。 */
    int activate() { return focusedAction(); }

    static String label(int action, boolean favorite) {
        switch (action) {
            case ACT_DOWNLOAD: return "下载";
            case ACT_CANCEL: return "取消下载";
            case ACT_BACKGROUND: return "后台下载";
            case ACT_ENTER: return "进入游戏";
            case ACT_RETRY: return "重试";
            case ACT_UPDATE: return "立即更新";
            case ACT_FAVORITE: return favorite ? "取消收藏" : "收藏游戏";
            case ACT_CLOSE: return "关闭";
            default: return "";
        }
    }

    static String statusLine(int state, int percent, String error) {
        return statusLine(state, percent, error, null, null);
    }

    /** 可更新态带版本号时写明「已安装 → 可更新」，让用户在「直接进旧版 / 立即更新」之间选得明白。 */
    static String statusLine(int state, int percent, String error,
                             String activeVersion, String latestVersion) {
        switch (normalize(state)) {
            case HallCardText.DOWNLOADING:
                return "下载中 " + Math.max(0, Math.min(99, percent)) + "%";
            case HallCardText.READY:
                return "已下载完成，可以进入游戏";
            case HallCardText.UPDATABLE:
                if (error != null && !error.isEmpty()) return "更新失败：" + error;
                if (activeVersion != null && !activeVersion.isEmpty()
                        && latestVersion != null && !latestVersion.isEmpty()) {
                    return "已安装 v" + activeVersion + " → 可更新至 v" + latestVersion
                            + " · 更新保留存档与分数";
                }
                return "发现新版本，更新后保留存档与分数";
            case HallCardText.FAILED:
                return "下载失败" + (error == null || error.isEmpty() ? "" : "：" + error);
            default:
                return "尚未下载，选「下载」后可进入游戏";
        }
    }

    static float buttonWidth(int count) { return BUTTON_SPAN / Math.max(1, count); }

    static float buttonX(int slot, int count) { return BUTTON_LEFT + slot * buttonWidth(count); }

    /** 触摸命中按钮序号，未命中返回 -1。 */
    int buttonAt(float x, float y) {
        int count = actionCount();
        if (y < BUTTON_Y || y > BUTTON_Y + BUTTON_H) return -1;
        float width = buttonWidth(count);
        for (int slot = 0; slot < count; slot++) {
            float left = buttonX(slot, count);
            if (x >= left && x <= left + width) return slot;
        }
        return -1;
    }

    private static int normalize(int state) {
        return state == HallCardText.DOWNLOADING || state == HallCardText.READY
                || state == HallCardText.FAILED || state == HallCardText.UPDATABLE
                ? state : HallCardText.MISSING;
    }
}
