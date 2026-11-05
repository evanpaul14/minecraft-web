package java.util.concurrent;

/** Web shim: no work stealing, tasks run inline. */
public class ForkJoinPool extends InlineExecutorService {
    public interface ForkJoinWorkerThreadFactory {
        ForkJoinWorkerThread newThread(ForkJoinPool pool);
    }

    private static final ForkJoinPool COMMON = new ForkJoinPool(1);
    private final int parallelism;

    public ForkJoinPool() { this(1); }
    public ForkJoinPool(int parallelism) { this.parallelism = parallelism; }
    public ForkJoinPool(int parallelism, ForkJoinWorkerThreadFactory factory,
                        Thread.UncaughtExceptionHandler handler, boolean asyncMode) {
        this.parallelism = parallelism;
    }

    public static ForkJoinPool commonPool() { return COMMON; }
    public static int getCommonPoolParallelism() { return 1; }
    public int getParallelism() { return parallelism; }
}
