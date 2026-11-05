package java.util.concurrent;

public class Executors {
    private Executors() {}

    public static ExecutorService newFixedThreadPool(int nThreads) { return new InlineExecutorService(); }
    public static ExecutorService newFixedThreadPool(int nThreads, ThreadFactory f) { return new InlineExecutorService(); }
    public static ExecutorService newCachedThreadPool() { return new InlineExecutorService(); }
    public static ExecutorService newCachedThreadPool(ThreadFactory f) { return new InlineExecutorService(); }
    public static ExecutorService newSingleThreadExecutor() { return new InlineExecutorService(); }
    public static ExecutorService newSingleThreadExecutor(ThreadFactory f) { return new InlineExecutorService(); }
    public static ExecutorService newWorkStealingPool() { return new ForkJoinPool(); }
    public static ExecutorService newWorkStealingPool(int parallelism) { return new ForkJoinPool(parallelism); }
    public static ExecutorService newThreadPerTaskExecutor(ThreadFactory f) { return new InlineExecutorService(); }
    public static ExecutorService newVirtualThreadPerTaskExecutor() { return new InlineExecutorService(); }
    public static ScheduledExecutorService newScheduledThreadPool(int n) { return new ScheduledThreadPoolExecutor(n); }
    public static ScheduledExecutorService newScheduledThreadPool(int n, ThreadFactory f) { return new ScheduledThreadPoolExecutor(n); }
    public static ScheduledExecutorService newSingleThreadScheduledExecutor() { return new ScheduledThreadPoolExecutor(1); }
    public static ScheduledExecutorService newSingleThreadScheduledExecutor(ThreadFactory f) { return new ScheduledThreadPoolExecutor(1); }

    public static ThreadFactory defaultThreadFactory() {
        return r -> new Thread(r);
    }

    public static <T> Callable<T> callable(Runnable task, T result) {
        if (task == null) throw new NullPointerException();
        return () -> { task.run(); return result; };
    }

    public static Callable<Object> callable(Runnable task) {
        return callable(task, null);
    }
}
