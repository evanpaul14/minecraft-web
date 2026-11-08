package java.util.concurrent;

/**
 * Web shim helper. Executors run tasks inline, so a burst of work (world generation after the player joins) would hold the single
 * JS thread for minutes and starve the render fiber. After a task on a non-main thread, yield to the host if a time slice has
 * elapsed. The main thread never yields here: it is the render loop itself.
 */
final class WebYield {
    private static final long SLICE_NANOS = 12_000_000L;
    private static long last;

    private WebYield() {}

    static void maybe() {
        long now = System.nanoTime();
        if (now - last < SLICE_NANOS) return;
        if ("main".equals(Thread.currentThread().getName())) return;
        try { Thread.sleep(1); } catch (InterruptedException e) { /* ignore: cooperative yield only */ }
        last = System.nanoTime();
    }
}
