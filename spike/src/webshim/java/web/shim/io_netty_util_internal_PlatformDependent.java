package web.shim;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * PlatformDependent's static initializer probes Unsafe / direct memory, which does not exist on the web (its natives are
 * stubbed), so touching the class fails. Event loops only need a thread-safe queue; the JCTools queues are an optimisation.
 */
public final class io_netty_util_internal_PlatformDependent {
    private io_netty_util_internal_PlatformDependent() {}

    // PlatformDependent.<clinit> is skipped (webshim-stubs.txt), so these report the web's reality instead of the null-cause default
    public static boolean override_hasUnsafe() { return false; }
    public static boolean override_directBufferPreferred() { return false; }
    public static boolean override_useDirectBufferNoCleaner() { return false; }
    public static boolean override_canReliabilyFreeDirectBuffers() { return false; }
    public static boolean override_isAndroid() { return false; }
    public static int override_javaVersion() { return 21; }

    public static <T> Queue<T> override_newMpscQueue() { return new ConcurrentLinkedQueue<T>(); }
    public static <T> Queue<T> override_newMpscQueue(int maxCapacity) { return new ConcurrentLinkedQueue<T>(); }
    public static <T> Queue<T> override_newMpscQueue(int chunkSize, int maxCapacity) { return new ConcurrentLinkedQueue<T>(); }
    public static <T> Queue<T> override_newSpscQueue() { return new ConcurrentLinkedQueue<T>(); }
    public static <T> Queue<T> override_newFixedMpscQueue(int capacity) { return new ConcurrentLinkedQueue<T>(); }
    public static <T> Queue<T> override_newFixedMpscUnpaddedQueue(int capacity) { return new ConcurrentLinkedQueue<T>(); }
    public static <T> Queue<T> override_newFixedMpmcQueue(int capacity) { return new ConcurrentLinkedQueue<T>(); }
}
