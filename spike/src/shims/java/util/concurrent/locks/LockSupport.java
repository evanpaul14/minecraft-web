package java.util.concurrent.locks;

/**
 * Web shim: park may return spuriously, so non-main fibers just yield to the host for 1 ms. Without the yield the integrated
 * server spins in managedBlock and starves the render loop. The main thread never sleeps here (it is the render loop itself).
 */
public class LockSupport {
    private LockSupport() {}
    private static void yieldToHost() {
        if ("main".equals(Thread.currentThread().getName())) return;
        try { Thread.sleep(1); } catch (InterruptedException e) {}
    }
    public static void unpark(Thread thread) {}
    public static void park() { yieldToHost(); }
    public static void park(Object blocker) { yieldToHost(); }
    public static void parkNanos(long nanos) { yieldToHost(); }
    public static void parkNanos(Object blocker, long nanos) { yieldToHost(); }
    public static void parkUntil(long deadline) { yieldToHost(); }
    public static void parkUntil(Object blocker, long deadline) { yieldToHost(); }
}
