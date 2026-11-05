package web.shim;

/** Native libraries do not exist on the web; the WebGPU/WebAudio/canvas shims replace them. */
public final class com_mojang_blaze3d_platform_NativeLibrariesBootstrap {
    private com_mojang_blaze3d_platform_NativeLibrariesBootstrap() {}

    public static void override_loadLibraries() {}
    public static boolean override_isVulkanLoaderAvailable() { return false; }
}
