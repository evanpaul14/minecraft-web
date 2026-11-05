package java.lang.management;

import java.util.Collections;
import java.util.List;

/** Web shim: Runtime-backed beans. The browser exposes no per-thread or GC data. */
public final class ManagementFactory {
    private static final long START = System.currentTimeMillis();

    private ManagementFactory() {}

    private static final MemoryMXBean MEMORY = new MemoryMXBean() {
        public MemoryUsage getHeapMemoryUsage() {
            Runtime r = Runtime.getRuntime();
            long total = r.totalMemory();
            return new MemoryUsage(total, total - r.freeMemory(), total, 2L << 30);
        }
        public MemoryUsage getNonHeapMemoryUsage() { return new MemoryUsage(0, 0, 0, -1); }
        public int getObjectPendingFinalizationCount() { return 0; }
        public void gc() {}
    };

    private static final RuntimeMXBean RUNTIME = new RuntimeMXBean() {
        public String getName() { return "web"; }
        public String getVmName() { return "TeaVM WasmGC"; }
        public String getVmVendor() { return "TeaVM"; }
        public String getVmVersion() { return "0.16"; }
        public List<String> getInputArguments() { return Collections.emptyList(); }
        public long getUptime() { return System.currentTimeMillis() - START; }
        public long getStartTime() { return START; }
        public long getPid() { return 1; }
    };

    private static final ThreadMXBean THREADS = new ThreadMXBean() {
        public boolean isObjectMonitorUsageSupported() { return false; }
        public boolean isSynchronizerUsageSupported() { return false; }
        public int getThreadCount() { return 1; }
        public int getPeakThreadCount() { return 1; }
        public long[] getAllThreadIds() { return new long[] { 1 }; }
        public ThreadInfo[] dumpAllThreads(boolean m, boolean s) { return new ThreadInfo[0]; }
        public ThreadInfo getThreadInfo(long id) { return null; }
    };

    public static MemoryMXBean getMemoryMXBean() { return MEMORY; }
    public static RuntimeMXBean getRuntimeMXBean() { return RUNTIME; }
    public static ThreadMXBean getThreadMXBean() { return THREADS; }
    public static List<GarbageCollectorMXBean> getGarbageCollectorMXBeans() { return Collections.emptyList(); }
}
