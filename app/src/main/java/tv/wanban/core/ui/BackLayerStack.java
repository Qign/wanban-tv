package tv.wanban.core.ui;
import tv.wanban.core.hall.ArcadeView;
import tv.wanban.core.hall.DownloadIntroCard;

/**
 * v0.2.6.7（0.2.6.6 反馈 3 / A）：返回键覆盖层优先级栈，纯逻辑、无 Android 依赖，便于单测。
 *
 * <p>历史问题：{@code ArcadeView.handleBack()} 是逐对象 if 链，缺「市场未下载卡片的下载弹层」
 * 分支，于是该弹层弹着时按返回直接落到页面级逻辑，弹出「是否退出应用」。
 *
 * <p>现在顺序固定为：
 * <ol>
 *   <li>{@link #LAYER_CANCEL_DOWNLOADS} 大厅里还有下载在飞 → 先取消下载；</li>
 *   <li>{@link #LAYER_INTRO} 下载卡（{@code DownloadIntroCard}）弹着 → 只关卡片；</li>
 *   <li>{@link #LAYER_CARD_MENU} 卡片管理卡弹着 → 只关卡片；</li>
 *   <li>{@link #LAYER_HALL_EXIT} 退出确认弹着 → 只关确认；</li>
 *   <li>{@link #LAYER_PAUSE} 暂停面板弹着 → 关暂停面板；</li>
 *   <li>{@link #LAYER_HALL} 大厅页面级 → 先回顶，已在顶部才问退出；</li>
 *   <li>{@link #LAYER_PAUSE_OPEN} 游戏中 → 呼出暂停面板。</li>
 * </ol>
 * 也就是：四个覆盖层都会先被返回键关掉，全部关掉之后才轮到页面级回顶 / 退出。
 */
public final class BackLayerStack {

    /** 无覆盖层可关（保留给调用方做兜底，resolve 不会返回它）。 */
    static final int LAYER_NONE = 0;
    /** ① 大厅里有下载在飞：先取消下载。 */
    public static final int LAYER_CANCEL_DOWNLOADS = 1;
    /** ② 下载卡 / 未下载卡片弹层。 */
    public static final int LAYER_INTRO = 2;
    /** ③ 卡片管理卡。 */
    public static final int LAYER_CARD_MENU = 3;
    /** ④ 「是否退出应用」确认。 */
    public static final int LAYER_HALL_EXIT = 4;
    /** ⑤ 暂停面板。 */
    public static final int LAYER_PAUSE = 5;
    /** ⑥ 大厅页面级：回顶 / 退出。 */
    public static final int LAYER_HALL = 6;
    /** ⑦ 游戏中：呼出暂停面板。 */
    public static final int LAYER_PAUSE_OPEN = 7;

    private BackLayerStack() {}

    /**
     * 按固定优先级算出返回键要消费的层级。
     *
     * @param menuScreen       当前是否停在大厅（{@code screen == MENU}）
     * @param downloadsActive  大厅里是否还有下载在飞（对应 {@code library.downloading()}）
     * @param introVisible     下载卡 / 未下载卡片弹层是否可见
     * @param cardMenuVisible  卡片管理卡是否可见
     * @param exitVisible      「是否退出应用」是否可见
     * @param pauseVisible     暂停面板是否可见
     */
    public static int resolve(boolean menuScreen, boolean downloadsActive, boolean introVisible,
                       boolean cardMenuVisible, boolean exitVisible, boolean pauseVisible) {
        if (menuScreen && downloadsActive) return LAYER_CANCEL_DOWNLOADS;
        if (introVisible) return LAYER_INTRO;
        if (cardMenuVisible) return LAYER_CARD_MENU;
        if (exitVisible) return LAYER_HALL_EXIT;
        if (pauseVisible) return LAYER_PAUSE;
        if (menuScreen) return LAYER_HALL;
        return LAYER_PAUSE_OPEN;
    }

    /** 该层级是否属于「覆盖层」——覆盖层被返回键消费后不应再触发页面级退出。 */
    public static boolean isOverlay(int layer) {
        return layer >= LAYER_INTRO && layer <= LAYER_PAUSE;
    }
}
