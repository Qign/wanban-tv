package tv.wanban.service.apps;

import java.net.HttpURLConnection;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import tv.wanban.sdk.AppCallback;
import tv.wanban.sdk.AppTask;

/** A bounded worker queue with main-thread delivery and per-instance cancellation. */
final class AppSession {
    interface Failure { void failed(Throwable error); }
    interface Work<T> { T run(Job job) throws Exception; }
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(2, 2, 30,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), runnable -> {
                Thread thread = new Thread(runnable, "WanbanAppIO");
                thread.setDaemon(true);
                return thread;
            });
    static { IO.allowCoreThreadTimeOut(true); }
    private final Executor main;
    private final Failure failure;
    private final Set<Job> jobs = new HashSet<>();
    volatile boolean closed;

    AppSession(Executor main, Failure failure) { this.main = main; this.failure = failure; }

    final class Job implements AppTask {
        volatile boolean cancelled;
        volatile HttpURLConnection connection;
        FutureTask<?> future;
        @Override public void cancel() {
            cancelled = true;
            if (future != null) { future.cancel(true); IO.remove(future); }
            HttpURLConnection current = connection;
            if (current != null) current.disconnect();
            synchronized (jobs) { jobs.remove(this); }
        }
        void check() throws java.io.IOException {
            if (closed || cancelled || Thread.currentThread().isInterrupted())
                throw new java.io.IOException("CANCELLED");
        }
    }

    <T> AppTask submit(Work<T> work, AppCallback<T> callback) {
        Job job = new Job();
        job.future = new FutureTask<Void>(() -> {
            T value = null;
            String error = null;
            try { job.check(); value = work.run(job); }
            catch (Exception ex) {
                String message = ex.getMessage();
                error = ex instanceof java.net.SocketTimeoutException ? "TIMEOUT"
                        : message != null && message.matches("[A-Z_]{2,64}") ? message : "IO_ERROR";
            }
            final T result = value;
            final String problem = error;
            main.execute(() -> {
                synchronized (jobs) { jobs.remove(job); }
                if (!closed && !job.cancelled) deliver(callback, result, problem);
            });
            return null;
        });
        synchronized (jobs) {
            if (closed) return AppTask.NONE;
            if (jobs.size() >= 16) {
                main.execute(() -> deliver(callback, null, "TOO_MANY_TASKS"));
                return AppTask.NONE;
            }
            jobs.add(job);
        }
        try { IO.execute(job.future); }
        catch (java.util.concurrent.RejectedExecutionException busy) {
            synchronized (jobs) { jobs.remove(job); }
            main.execute(() -> deliver(callback, null, "HOST_BUSY"));
        }
        return job;
    }

    <T> void deliver(AppCallback<T> callback, T value, String error) {
        if (closed || callback == null) return;
        try { callback.onResult(value, error); }
        catch (Throwable ex) { failure.failed(ex); }
    }

    void close() {
        closed = true;
        Job[] copy;
        synchronized (jobs) { copy = jobs.toArray(new Job[0]); jobs.clear(); }
        for (Job job : copy) job.cancel();
    }
}
