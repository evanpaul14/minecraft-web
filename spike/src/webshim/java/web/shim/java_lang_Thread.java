package web.shim;

public final class java_lang_Thread {
    private java_lang_Thread() {}

    public static void dumpStack() { new Exception("Stack trace").printStackTrace(); }
    public static ThreadGroup getThreadGroup(Thread self) { return null; }
    public static void setContextClassLoader(Thread self, ClassLoader cl) {}
    public static long threadId(Thread self) { return self.getId(); }
}
