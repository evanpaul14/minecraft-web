package web.shim;

import com.mojang.renderpearl.api.device.BackendCreationException;
import com.mojang.renderpearl.api.device.GpuBackend;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;

/**
 * Placeholder WebGPU backend: the seam where Phase 3 plugs in. The page's canvas is created by
 * {@link com_mojang_blaze3d_platform_Window#override_createWindow}, so this only hands out the device.
 */
public final class WebGpuBackend implements GpuBackend {
    public static final WebGpuBackend INSTANCE = new WebGpuBackend();

    private WebGpuBackend() {}

    @Override public String getName() { return "WebGPU"; }
    @Override public void loadLibrary() throws BackendCreationException {}
    @Override public void unloadLibrary() {}
    @Override public long createWindow(String title, int width, int height, long flags) {
        WebHost.createWindow(width, height, title);
        return 1L;
    }
    @Override public GpuDevice createDevice(GpuDebugOptions options) throws BackendCreationException {
        return new FrontendGpuDevice(new WebGpuDevice());
    }
}
