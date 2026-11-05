package java.lang.management;

public interface ThreadMXBean {
    boolean isObjectMonitorUsageSupported();
    boolean isSynchronizerUsageSupported();
    int getThreadCount();
    int getPeakThreadCount();
    long[] getAllThreadIds();
    ThreadInfo[] dumpAllThreads(boolean lockedMonitors, boolean lockedSynchronizers);
    ThreadInfo getThreadInfo(long id);
}
