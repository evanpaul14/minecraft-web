package web.shim;

public final class java_lang_SecurityManager {
    private java_lang_SecurityManager() {}

    public static Class<?>[] getClassContext(SecurityManager self) { return new Class<?>[0]; }
    public static ThreadGroup getThreadGroup(SecurityManager self) { return null; }
}
