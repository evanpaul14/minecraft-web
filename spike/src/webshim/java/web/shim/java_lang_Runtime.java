package web.shim;

import java.io.IOException;

public final class java_lang_Runtime {
    private java_lang_Runtime() {}

    public static void addShutdownHook(Runtime self, Thread hook) {}
    public static boolean removeShutdownHook(Runtime self, Thread hook) { return false; }
    /** Browser heap budget is not queryable synchronously; report a fixed 2 GiB. */
    public static long maxMemory(Runtime self) { return 2L << 30; }
    public static Process exec(Runtime self, String command) throws IOException { throw new IOException("Cannot run a process on the web"); }
    public static Process exec(Runtime self, String[] cmdarray, String[] envp) throws IOException { throw new IOException("Cannot run a process on the web"); }
}
