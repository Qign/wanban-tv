package tv.wanban.sdk;
import java.util.concurrent.Callable;
/** Session-scoped jobs. Work runs on bounded workers; all callbacks run on main.
 * Cancellation interrupts cooperatively and suppresses delivery. Timers use uptime,
 * continue during app pause, and are cancelled on session close. No process persistence. */
public interface AppJobs {
    <T> AppTask run(Callable<T> work, AppCallback<T> callback);
    AppTask after(long delayMs, AppCallback<Long> callback);
    /** Fixed delay after main-thread delivery, minimum 100ms, no catch-up burst. */
    AppTask repeat(long initialDelayMs, long intervalMs, AppCallback<Long> callback);
}
