package tv.wanban.arcade;

/**
 * v0.2.5.1: 大厅第三个 Tab「设置」的行定义与取值文案。
 *
 * <p>只有六行，全部是"看得见、改得动"的项：版本号、检查更新、下载代理加速、
 * 按键识别调试、音效总开关、手机方向键样式。纯静态方法，单测直接断言。
 */
final class SettingsPage {
    static final int ROW_VERSION = 0;
    static final int ROW_UPDATE = 1;
    static final int ROW_ACCELERATOR = 2;
    static final int ROW_KEY_DEBUG = 3;
    static final int ROW_SOUND = 4;
    static final int ROW_PAD_STYLE = 5;
    static final int ROW_COUNT = 6;

    /** 检查更新的动作码，0 表示该行不是动作行。 */
    static final int ACTION_CHECK_UPDATE = 1;

    /* v0.3.0：设置行跟着大厅内容区栅格走 —— 顶边对齐内容区顶线，
       行高 88px、行间距 24px（卡片间距 token）。 */
    private static final float TOP = UiTokens.CONTENT_TOP;
    private static final float ROW_H = 88f * UiTokens.BOARD_TO_DESIGN;
    private static final float ROW_GAP = UiTokens.CARD_GAP;

    private SettingsPage() { }

    static String title(int row) {
        switch (row) {
            case ROW_VERSION: return "版本";
            case ROW_UPDATE: return "检查更新";
            case ROW_ACCELERATOR: return "下载代理加速";
            case ROW_KEY_DEBUG: return "按键调试";
            case ROW_SOUND: return "音效";
            case ROW_PAD_STYLE: return "手机方向键";
            default: return "";
        }
    }

    /** 可以用左右键切换 / OK 切换的行。 */
    static boolean toggle(int row) {
        return row == ROW_ACCELERATOR || row == ROW_KEY_DEBUG || row == ROW_SOUND || row == ROW_PAD_STYLE;
    }

    static int action(int row) {
        return row == ROW_UPDATE ? ACTION_CHECK_UPDATE : 0;
    }

    static String value(int row, String version, boolean accelerator, boolean keyDebug,
                        boolean sound, boolean stick) {
        switch (row) {
            case ROW_VERSION: return version;
            case ROW_UPDATE: return "OK 检查更新";
            case ROW_ACCELERATOR: return accelerator ? "开（gh-proxy.org）" : "关（raw 直连）";
            case ROW_KEY_DEBUG: return keyDebug ? "开（显示操作提示）" : "关";
            case ROW_SOUND: return sound ? "开" : "关";
            case ROW_PAD_STYLE: return stick ? "摇杆（八向）" : "方向键（上下左右）";
            default: return "";
        }
    }

    static float rowTop(int row) {
        int index = Math.max(0, row);
        return TOP + index * (ROW_H + ROW_GAP);
    }

    static float rowHeight() { return ROW_H; }

    static int rowAt(float y) {
        for (int row = 0; row < ROW_COUNT; row++) {
            float top = rowTop(row);
            if (y >= top && y <= top + ROW_H) return row;
        }
        return -1;
    }
}
