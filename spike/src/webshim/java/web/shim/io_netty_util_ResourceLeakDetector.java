package web.shim;

/** addExclusions verifies the names via Class.getDeclaredMethods(), which is empty on the web; the exclusions only trim leak-report stacks. */
public final class io_netty_util_ResourceLeakDetector {
    private io_netty_util_ResourceLeakDetector() {}

    public static void override_addExclusions(Class<?> clz, String[] methodNames) { }
}
