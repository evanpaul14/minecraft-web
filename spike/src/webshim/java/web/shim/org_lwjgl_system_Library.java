package web.shim;

import java.util.function.Consumer;

/** LWJGL's JNI library is never loaded on the web; its natives are replaced by shims. */
public final class org_lwjgl_system_Library {
    private org_lwjgl_system_Library() {}

    public static void override_loadSystem(String name, String module) {}
    public static void override_loadSystem(Consumer<String> load, Consumer<String> loadLibrary, Class<?> context, String name, String module) {}
}
