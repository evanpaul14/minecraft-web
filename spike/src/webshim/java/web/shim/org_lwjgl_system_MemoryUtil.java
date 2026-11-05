package web.shim;

/** Constants the JNI layer would report; a wasm host has fixed values. */
public final class org_lwjgl_system_MemoryUtil {
    private org_lwjgl_system_MemoryUtil() {}

    public static int override_ngetPageSize() { return 65536; }
    public static int override_ngetCacheLineSize() { return 64; }
}
