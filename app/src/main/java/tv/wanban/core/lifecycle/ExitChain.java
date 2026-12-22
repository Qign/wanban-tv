package tv.wanban.core.lifecycle;

/**
 * v0.3.0.10：真退出链路（纯逻辑，无 Android 依赖，单测可直接驱动）。
 *
 * <p>此前大厅确认框点「退出」只调了一次 {@code finish()}：Activity 结束了，但任务留在
 * 最近任务里可恢复、进程也常驻后台，用户从桌面再进来看到的是旧快照而不是冷启动。
 *
 * <p>现在的顺序固定为三步，任何一步单独做都不够：
 * <ol>
 *   <li>{@code finishAffinity()} —— 把本任务里的所有 Activity（大厅 + 内嵌网页容器）一次关掉，
 *       避免只关最上面那层、下面的页面又活过来；</li>
 *   <li>{@code finishAndRemoveTask()} —— 把任务从最近任务列表里摘掉，系统不再保留可恢复快照；</li>
 *   <li>延迟结束进程 —— 前两步是异步排队的，立刻 kill 会让系统还没记完「任务已移除」，
 *       所以留一个短延迟再自杀，保证下次启动一定是冷启动。</li>
 * </ol>
 *
 * <p>只在「用户明确要退出」时调用（大厅退出确认框）。H5 扫码浮层、WebView 返回、
 * 后台切换都不走这里，不会被误杀。
 */
public final class ExitChain {

    /** 延迟多久结束进程：够系统把 finish/removeTask 落库，又不至于让用户看到空屏。 */
    public static final long KILL_DELAY_MS = 300L;

    /** 宿主能力注入：把 Android API 藏在接口后面，单测用假的实现验顺序。 */
    public interface Host {
        void finishAffinity();
        void finishAndRemoveTask();
        void killProcessAfter(long delayMs);
    }

    private ExitChain() { }

    public static void run(Host host) {
        if (host == null) return;
        host.finishAffinity();
        host.finishAndRemoveTask();
        host.killProcessAfter(KILL_DELAY_MS);
    }
}
