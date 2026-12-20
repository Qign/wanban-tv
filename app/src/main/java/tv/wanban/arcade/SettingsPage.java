package tv.wanban.arcade;

/**
 * v0.2.5.1: 大厅第三个 Tab「设置」的行定义与取值文案。
 *
 * <p>行内容：版本号、手机手柄（v0.3.0.1 新增）、检查更新、下载代理加速、
 * 按键识别调试、音效总开关、手机方向键样式。纯静态方法，单测直接断言。
 *
 * <p>v0.3.0.5：手机手柄从「点 OK 弹浮层」的动作行改成功能开关行。
 * <ul>
 *   <li>默认关闭，并记住上次状态（持久化在 ArcadeView）；</li>
 *   <li>打开才启动服务、允许扫码配对；关闭即停服务、断开手机、立刻释放端口，
 *       旧二维码同时失效——开关是 TV 侧唯一的整体断开口；</li>
 *   <li>右侧文案 = 开关状态 + 连接状态，例如「开 · 已连接 · 1P」「关」。</li>
 * </ul>
 */
final class SettingsPage {
    static final int ROW_VERSION = 0;
    /* v0.3.0.1：手机手柄常驻入口放靠上，紧跟版本号，其余行整体顺延。 */
    static final int ROW_PHONE_PAD = 1;
    static final int ROW_UPDATE = 2;
    static final int ROW_ACCELERATOR = 3;
    static final int ROW_KEY_DEBUG = 4;
    static final int ROW_SOUND = 5;
    static final int ROW_PAD_STYLE = 6;
    static final int ROW_COUNT = 7;

    /** 检查更新的动作码，0 表示该行不是动作行。 */
    static final int ACTION_CHECK_UPDATE = 1;

    /** 关闭状态下的固定文案。 */
    static final String PHONE_PAD_OFF = "关";
    /** 未知连接状态时的兜底文案。 */
    static final String PHONE_PAD_IDLE = "未连接";

    /* v0.3.0：设置行跟着大厅内容区栅格走 —— 顶边对齐内容区顶线，
       行高 88px、行间距 24px（卡片间距 token）。 */
    private static final float TOP = UiTokens.CONTENT_TOP;
    private static final float ROW_H = 88f * UiTokens.BOARD_TO_DESIGN;
    private static final float ROW_GAP = UiTokens.CARD_GAP;

    private SettingsPage() { }

    static String title(int row) {
        switch (row) {
            case ROW_VERSION: return "版本";
            case ROW_PHONE_PAD: return "手机手柄";
            case ROW_UPDATE: return "检查更新";
            case ROW_ACCELERATOR: return "下载代理加速";
            case ROW_KEY_DEBUG: return "按键调试";
            case ROW_SOUND: return "音效";
            case ROW_PAD_STYLE: return "手机方向键";
            default: return "";
        }
    }

    /** 可以用左右键切换 / OK 切换的行。v0.3.0.5 起手机手柄也是开关行。 */
    static boolean toggle(int row) {
        return row == ROW_PHONE_PAD || row == ROW_ACCELERATOR || row == ROW_KEY_DEBUG
                || row == ROW_SOUND || row == ROW_PAD_STYLE;
    }

    static int action(int row) {
        if (row == ROW_UPDATE) return ACTION_CHECK_UPDATE;
        return 0;
    }

    static String value(int row, String version, boolean accelerator, boolean keyDebug,
                        boolean sound, boolean stick) {
        return value(row, version, accelerator, keyDebug, sound, stick, false, PHONE_PAD_IDLE);
    }

    /** v0.3.0.5 兼容重载：只给连接状态、视为开关已打开（旧调用点不用一次改到底）。 */
    static String value(int row, String version, boolean accelerator, boolean keyDebug,
                        boolean sound, boolean stick, String phonePad) {
        return value(row, version, accelerator, keyDebug, sound, stick, true, phonePad);
    }

    /**
     * @param phonePadOn     手机手柄开关是否打开
     * @param phonePadStatus 连接状态文案（未连接 / 等待扫码 / 已连接 · 1P）
     */
    static String value(int row, String version, boolean accelerator, boolean keyDebug,
                        boolean sound, boolean stick, boolean phonePadOn, String phonePadStatus) {
        switch (row) {
            case ROW_VERSION: return version;
            case ROW_PHONE_PAD: return phonePadText(phonePadOn, phonePadStatus);
            case ROW_UPDATE: return "OK 检查更新";
            case ROW_ACCELERATOR: return accelerator ? "开（gh-proxy.org）" : "关（raw 直连）";
            case ROW_KEY_DEBUG: return keyDebug ? "开（显示操作提示）" : "关";
            case ROW_SOUND: return sound ? "开" : "关";
            case ROW_PAD_STYLE: return stick ? "摇杆（八向）" : "方向键（上下左右）";
            default: return "";
        }
    }

    /** 「关」或「开 · 已连接 · 1P」，一行说清开关与连接两层状态。 */
    static String phonePadText(boolean on, String status) {
        if (!on) return PHONE_PAD_OFF;
        String state = status == null || status.isEmpty() ? PHONE_PAD_IDLE : status;
        return "开 · " + state;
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
