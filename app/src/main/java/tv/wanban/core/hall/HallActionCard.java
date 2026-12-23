package tv.wanban.core.hall;

/**
 * v0.2.5.1: 大厅卡片上按菜单键弹出的「操作卡」。
 *
 * <p>能做什么完全取决于卡片本身：任何卡都能进入/收藏/关闭；已下载的 FC 卡多一个
 * "移除下载"（要按两次 OK 才真的删文件）；网页恐龙多一个"在浏览器打开"。
 */
public final class HallActionCard {
    static final int ACT_ENTER = 0;
    static final int ACT_FAVORITE = 1;
    static final int ACT_REMOVE = 2;
    static final int ACT_BROWSER = 3;
    static final int ACT_CLOSE = 4;
    static final int ACT_NONE = -1;

    private String gameId;
    private int[] actions = new int[0];
    private int index;
    private boolean favorite;
    private boolean confirmRemove;

    void open(String id, boolean isFavorite, boolean removable, boolean browserEntry) {
        gameId = id;
        favorite = isFavorite;
        int count = 3 + (removable ? 1 : 0) + (browserEntry ? 1 : 0);
        int[] list = new int[count];
        int at = 0;
        list[at++] = ACT_ENTER;
        list[at++] = ACT_FAVORITE;
        if (removable) list[at++] = ACT_REMOVE;
        if (browserEntry) list[at++] = ACT_BROWSER;
        list[at] = ACT_CLOSE;
        actions = list;
        index = 0;
        confirmRemove = false;
    }

    void close() {
        gameId = null;
        actions = new int[0];
        confirmRemove = false;
    }

    boolean visible() { return gameId != null && !gameId.isEmpty(); }

    String gameId() { return gameId; }

    boolean favorite() { return favorite; }

    void setFavorite(boolean value) { favorite = value; }

    boolean awaitingConfirm() { return confirmRemove; }

    int[] actions() { return actions; }

    int actionCount() { return actions.length; }

    int focused() { return Math.max(0, Math.min(actionCount() - 1, index)); }

    int focusedAction() { return actions.length == 0 ? ACT_NONE : actions[focused()]; }

    void moveUp() {
        if (index > 0) index--;
        confirmRemove = false;
    }

    void moveDown() {
        if (index + 1 < actionCount()) index++;
        confirmRemove = false;
    }

    void focus(int slot) {
        if (slot >= 0 && slot < actionCount()) index = slot;
        confirmRemove = false;
    }

    static String label(int action, boolean favorite) {
        switch (action) {
            case ACT_ENTER: return "进入游戏";
            case ACT_FAVORITE: return favorite ? "取消收藏" : "收藏";
            case ACT_REMOVE: return "移除下载";
            case ACT_BROWSER: return "在浏览器打开";
            case ACT_CLOSE: return "关闭";
            default: return "";
        }
    }

    String hint() {
        return confirmRemove ? "再按一次 OK 确认移除（只删本地 ROM 文件）" : "菜单键关闭";
    }

    /**
     * 返回这次要执行的动作；"移除下载"第一次只变成待确认状态，返回 {@link #ACT_NONE}。
     */
    int activate() {
        int action = focusedAction();
        if (action == ACT_NONE) return ACT_NONE;
        if (action == ACT_REMOVE && !confirmRemove) {
            confirmRemove = true;
            return ACT_NONE;
        }
        confirmRemove = false;
        return action;
    }

    static final float ITEM_X = 420f;
    static final float ITEM_W = 440f;
    static final float ITEM_H = 58f;
    static final float ITEM_TOP = 300f;
    static final float ITEM_GAP = 14f;

    static float itemY(int slot) { return ITEM_TOP + slot * (ITEM_H + ITEM_GAP); }

    int itemAt(float x, float y) {
        if (x < ITEM_X || x > ITEM_X + ITEM_W) return -1;
        for (int slot = 0; slot < actionCount(); slot++) {
            float top = itemY(slot);
            if (y >= top && y <= top + ITEM_H) return slot;
        }
        return -1;
    }
}
