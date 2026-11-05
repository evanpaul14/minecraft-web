package web.shim;

import com.mojang.renderpearl.api.device.BackendCreationException;

public final class com_mojang_renderpearl_backend_vulkan_VulkanBackend {
    private com_mojang_renderpearl_backend_vulkan_VulkanBackend() {}

    public static BackendCreationException override_checkBackendAvailable() { return null; }
}
