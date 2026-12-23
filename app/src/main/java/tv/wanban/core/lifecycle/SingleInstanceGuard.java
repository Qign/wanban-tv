package tv.wanban.core.lifecycle;
import tv.wanban.service.web.WebGameModule;

/**
 * v0.3.0.10：应用只允许一个实例的纯逻辑登记表。
 *
 * <p>真机反馈「应用能多开」有两个来源，这里分别管住：
 * <ul>
 *   <li><b>桌面/大厅重复进入</b>：Activity 侧靠 manifest 的 singleTask + onNewIntent 复用，
 *       不归这里管；</li>
 *   <li><b>大厅重复点同一张网页卡片</b>：{@link WebGameModule#openEmbedded} 在 startActivity 前
 *       先问一次，只要那个网页应用已经开着就直接返回，不再叠第二个容器。</li>
 * </ul>
 *
 * <p>登记表刻意做成静态、无 Android 依赖，单测可以直接驱动，不依赖真机 Instrumentation。
 * 容器销毁时务必 {@link #closeWeb(String)}，否则一次异常退出会让之后所有网页应用都点不开。
 */
public final class SingleInstanceGuard {

    private static String openWebGameId = "";
    private static int openWebInstances;

    private SingleInstanceGuard() { }

    /** 容器已经建起来（onCreate 之后 / startActivity 之后）登记一次。 */
    public static synchronized void openWeb(String gameId) {
        openWebInstances++;
        openWebGameId = gameId == null ? "" : gameId;
        if (openWebInstances > 1) openWebInstances = 1;
    }

    /** 容器销毁时注销；gameId 对不上就不动，避免复用的实例把新游戏的登记抹掉。 */
    public static synchronized void closeWeb(String gameId) {
        if (openWebInstances <= 0) return;
        if (gameId == null || !openWebGameId.equals(gameId)) return;
        openWebInstances = 0;
        openWebGameId = "";
    }

    /** @return true = 这个网页应用已经开着，调用方不要再 startActivity。 */
    public static synchronized boolean webAlreadyOpen(String gameId) {
        return openWebInstances > 0 && gameId != null && openWebGameId.equals(gameId);
    }

    /** 当前开着的网页应用 id，空串表示没有。自检/单测用。 */
    public static synchronized String openWebGame() {
        return openWebInstances > 0 ? openWebGameId : "";
    }

    /** 单测用：把登记表恢复到冷启动状态。 */
    public static synchronized void reset() {
        openWebGameId = "";
        openWebInstances = 0;
    }
}
