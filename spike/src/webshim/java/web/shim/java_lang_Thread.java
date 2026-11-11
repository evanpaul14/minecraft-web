package web.shim;

public final class java_lang_Thread {
    private java_lang_Thread() {}

    public static void dumpStack() { new Exception("Stack trace").printStackTrace(); }
    public static ThreadGroup getThreadGroup(Thread self) { return null; }
    public static void setContextClassLoader(Thread self, ClassLoader cl) {}
    public static Thread.State getState(Thread self) { return Thread.State.RUNNABLE; }
    /**
     * Fibers are cooperative: a non-main fiber spinning on a condition another fiber must change would spin forever, so it
     * sleeps instead (e.g. the mesher waiting for the render thread to drain the terrain staging buffer). The main thread
     * keeps the no-op.
     */
    public static void onSpinWait() {
        if ("main".equals(Thread.currentThread().getName())) return;
        try { Thread.sleep(1); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    public static void sleep(java.time.Duration d) throws InterruptedException { Thread.sleep(d.toMillis()); }
    public static Thread _new(ThreadGroup group, Runnable target, String name) { return new Thread(target, name); }
    public static long threadId(Thread self) { return self.getId(); }
}
