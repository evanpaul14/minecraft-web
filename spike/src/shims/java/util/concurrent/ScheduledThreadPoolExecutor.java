package java.util.concurrent;

/**
 * Web shim: delays are ignored and periodic tasks run exactly once, immediately.
 * TODO(phase 4): real timer-driven scheduling.
 */
public class ScheduledThreadPoolExecutor extends ThreadPoolExecutor implements ScheduledExecutorService {
    public ScheduledThreadPoolExecutor(int corePoolSize) { super(corePoolSize, Integer.MAX_VALUE, 0L, TimeUnit.NANOSECONDS, null); }
    public ScheduledThreadPoolExecutor(int corePoolSize, ThreadFactory threadFactory) { super(corePoolSize, Integer.MAX_VALUE, 0L, TimeUnit.NANOSECONDS, null, threadFactory); }

    private static final class Scheduled<V> extends FutureTask<V> implements ScheduledFuture<V> {
        Scheduled(Callable<V> c) { super(c); }
        public long getDelay(TimeUnit unit) { return 0; }
        public int compareTo(Delayed o) { return 0; }
    }

    public BlockingQueue<Runnable> getQueue() { return new LinkedBlockingQueue<>(); }
    public void setContinueExistingPeriodicTasksAfterShutdownPolicy(boolean value) {}
    public void setExecuteExistingDelayedTasksAfterShutdownPolicy(boolean value) {}
    public void setRemoveOnCancelPolicy(boolean value) {}

    // Tasks run inline, so a task that reschedules itself with a delay (authlib's RetryableFetch after a failed request)
    // would recurse without bound. With no timers yet, delayed work scheduled from inside a running scheduled task is dropped.
    private int depth;

    private <V> ScheduledFuture<V> submit(Callable<V> callable, long delay) {
        Scheduled<V> f = new Scheduled<>(callable);
        if (depth > 0 && delay > 0) { f.cancel(false); return f; }
        depth++;
        try { execute(f); } finally { depth--; }
        return f;
    }

    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        return submit(Executors.callable(command, (Void) null), delay);
    }

    public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
        return submit(callable, delay);
    }

    public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period, TimeUnit unit) {
        return schedule(command, initialDelay, unit);
    }

    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable command, long initialDelay, long delay, TimeUnit unit) {
        return schedule(command, initialDelay, unit);
    }
}
