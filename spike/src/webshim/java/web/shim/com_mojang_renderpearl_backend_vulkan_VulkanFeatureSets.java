package web.shim;

/** Vulkan feature-set registration needs LWJGL native structs; the WebGPU backend replaces Vulkan on the web. */
public final class com_mojang_renderpearl_backend_vulkan_VulkanFeatureSets {
    private com_mojang_renderpearl_backend_vulkan_VulkanFeatureSets() {}

    public static void override_bootstrap() {}
}
