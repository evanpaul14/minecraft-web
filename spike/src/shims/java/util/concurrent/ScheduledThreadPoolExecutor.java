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

    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        Scheduled<Void> f = new Scheduled<>(Executors.callable(command, (Void) null));
        execute(f);
        return f;
    }

    public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
        Scheduled<V> f = new Scheduled<>(callable);
        execute(f);
        return f;
    }

    public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period, TimeUnit unit) {
        return schedule(command, initialDelay, unit);
    }

    public ScheduledFuture<?> scheduleWithFixedDelay(Runnable command, long initialDelay, long delay, TimeUnit unit) {
        return schedule(command, initialDelay, unit);
    }
}
