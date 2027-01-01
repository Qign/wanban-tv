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
final class AppSession implements tv.wanban.sdk.AppJobs {
    interface Failure { void failed(Throwable error); }
    interface Work<T> { T run(Job job) throws Exception; }
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(2, 2, 30,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), runnable -> {
                Thread thread = new Thread(runnable, "WanbanAppIO");
                thread.setDaemon(true);
                return thread;
            });
    static { IO.allowCoreThreadTimeOut(true); }
    private static final java.util.concurrent.ScheduledThreadPoolExecutor CLOCK =
            new java.util.concurrent.ScheduledThreadPoolExecutor(1, runnable -> {
                Thread thread=new Thread(runnable,"WanbanAppTimer"); thread.setDaemon(true); return thread;
            });
    static { CLOCK.setRemoveOnCancelPolicy(true); }
    private final Executor main;
    private final Failure failure;
    private final Set<Job> jobs = new HashSet<>();
    volatile boolean closed;

    AppSession(Executor main, Failure failure) { this.main = main; this.failure = failure; }

    final class Job implements AppTask {
        volatile boolean cancelled;
        volatile HttpURLConnection connection;
        volatile java.util.concurrent.Future<?> future;
        @Override public synchronized void cancel() {
            cancelled = true;
            if (future != null) { future.cancel(true); if(future instanceof Runnable) IO.remove((Runnable)future); }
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
            catch (Throwable fatal) {
                main.execute(()->{
                    synchronized(jobs){jobs.remove(job);}
                    if(!closed&&!job.cancelled){close();failure.failed(fatal);}
                });
                return null;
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
                main.execute(() -> { if(!job.cancelled)deliver(callback, null, "TOO_MANY_TASKS"); });
                return job;
            }
            jobs.add(job);
        }
        try { IO.execute((Runnable)job.future); }
        catch (java.util.concurrent.RejectedExecutionException busy) {
            synchronized (jobs) { jobs.remove(job); }
            main.execute(() -> { if(!job.cancelled)deliver(callback, null, "HOST_BUSY"); });
        }
        return job;
    }

    @Override public <T> AppTask run(java.util.concurrent.Callable<T> work, AppCallback<T> callback) {
        return submit(job -> {
            if(work==null)throw new java.io.IOException("INVALID_TASK");
            return work.call();
        },callback);
    }
    @Override public AppTask after(long delayMs,AppCallback<Long> callback) {
        return timer(delayMs,0,callback);
    }
    @Override public AppTask repeat(long delayMs,long intervalMs,AppCallback<Long> callback) {
        if(intervalMs<100)return reject(callback,"INVALID_INTERVAL");
        return timer(delayMs,intervalMs,callback);
    }
    private AppTask reject(AppCallback<Long> callback,String error) {
        Job job=new Job();
        main.execute(()->{if(!job.cancelled)deliver(callback,null,error);});
        return job;
    }
    private AppTask timer(long delayMs,long intervalMs,AppCallback<Long> callback) {
        if(delayMs<0||delayMs>86400000L||intervalMs>86400000L||callback==null)
            return reject(callback,"INVALID_TIMER");
        Job job=new Job();
        synchronized(jobs) {
            if(closed)return AppTask.NONE;
            if(jobs.size()>=16)return reject(callback,"TOO_MANY_TASKS");
            jobs.add(job);
        }
        Runnable tick=new Runnable() {
            long count;
            @Override public void run() {
                main.execute(()->{
                    if(closed||job.cancelled)return;
                    if(intervalMs==0)synchronized(jobs){jobs.remove(job);}
                    deliver(callback,++count,null);
                    if(intervalMs>0)synchronized(job) {
                        if(!closed&&!job.cancelled)job.future=CLOCK.schedule(this,intervalMs,TimeUnit.MILLISECONDS);
                    }
                });
            }
        };
        synchronized(job) {
            if(!closed&&!job.cancelled)job.future=CLOCK.schedule(tick,delayMs,TimeUnit.MILLISECONDS);
        }
        return job;
    }

    <T> void deliver(AppCallback<T> callback, T value, String error) {
        if (closed || callback == null) return;
        try { callback.onResult(value, error); }
        catch (Throwable ex) { close(); failure.failed(ex); }
    }

    void close() {
        closed = true;
        Job[] copy;
        synchronized (jobs) { copy = jobs.toArray(new Job[0]); jobs.clear(); }
        for (Job job : copy) job.cancel();
    }
}
