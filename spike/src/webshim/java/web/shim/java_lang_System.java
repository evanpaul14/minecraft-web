package web.shim;

import java.util.Collections;
import java.util.Map;

/** Members missing from TeaVM's java.lang.System. */
public final class java_lang_System {
    private java_lang_System() {}

    /** The tab cannot exit; unwind with an Error so callers stop. */
    public static void exit(int status) { throw new Error("System.exit(" + status + ")"); }

    public static void load(String filename) { throw new UnsatisfiedLinkError("native libraries are unavailable on the web: " + filename); }
    public static void loadLibrary(String libname) { throw new UnsatisfiedLinkError("native libraries are unavailable on the web: " + libname); }
    public static String mapLibraryName(String libname) { return "lib" + libname + ".so"; }
    public static Map<String, String> getenv() { return Collections.emptyMap(); }

    /**
     * TeaVM reports os.name "TeaVM"; LWJGL's Platform rejects it. Present a Linux/x64 host so platform detection
     * (struct layouts, library naming) succeeds; no native library is ever loaded.
     */
    public static String override_getProperty(String key) {
        if ("os.name".equals(key)) return "Linux";
        if ("os.arch".equals(key)) return "amd64";
        return System.getProperties().getProperty(key);
    }
}
