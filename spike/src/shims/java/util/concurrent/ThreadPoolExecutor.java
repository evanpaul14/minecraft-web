package java.util.concurrent;

/** Web shim: tasks run inline, see InlineExecutorService. */
public class ThreadPoolExecutor extends InlineExecutorService {
    public ThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime, TimeUnit unit, BlockingQueue<Runnable> workQueue) {}
    public ThreadPoolExecutor(int corePoolSize, int maximumPoolSize, long keepAliveTime, TimeUnit unit, BlockingQueue<Runnable> workQueue, ThreadFactory threadFactory) {}

    public int getPoolSize() { return 0; }
    public int getActiveCount() { return 0; }
    public long getTaskCount() { return 0; }
    public long getCompletedTaskCount() { return 0; }
    public void allowCoreThreadTimeOut(boolean value) {}
    public void setCorePoolSize(int n) {}
    public void setMaximumPoolSize(int n) {}
}
