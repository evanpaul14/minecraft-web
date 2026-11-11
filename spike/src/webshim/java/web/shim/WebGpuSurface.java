package web.shim;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.GpuSurfaceBackend;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Surface over the page canvas's WebGPU context (see {@code surface*} in harness/web-host.js). Phase 3 first cut: the
 * acquire/present state machine is real and the host clears the canvas on present; {@link #blitFromTexture} waits for
 * textures and the command encoder.
 */
public final class WebGpuSurface implements GpuSurfaceBackend {
    private final BooleanSupplier vsync;
    private GpuSurface.Configuration config;
    private boolean acquired, closed, blitted;

    WebGpuSurface(BooleanSupplier vsync) { this.vsync = vsync; }

    @Override public void configure(GpuSurface.Configuration c) throws SurfaceException {
        if (closed) throw new SurfaceException("surface closed");
        config = c;
        acquired = false;
        WebHost.surfaceConfigure(c.width(), c.height(), c.presentMode().ordinal());
    }

    /** WebGPU presents in sync with the display; FIFO is always available, the others are accepted as aliases. */
    @Override public Collection<GpuSurface.PresentMode> supportedPresentModes() { return List.of(GpuSurface.PresentMode.FIFO); }

    @Override public boolean isSuboptimal() { return false; }
    
    @Override public void acquireNextTexture() throws SurfaceException {
        if (config == null) throw new SurfaceException("surface not configured");
        WebHost.surfaceAcquire();
        acquired = true;
    }

    /** Uploads the source's CPU bytes if they changed and has the host draw it over the acquired surface texture. */
    @Override public void blitFromTexture(CommandEncoderBackend encoder, GpuTextureView source) {
        int id = ((WebGpuTexture) source.texture()).sync();
        if (id >= 0) { WebHost.surfaceBlit(id); blitted = true; }
    }

    @Override public void present() {
        if (!acquired) return;
        WebHost.surfacePresent();
        WebGpuBuffer.endFrame();
        WebGpuCommandEncoder.pollReadbacks();
        blitted = false;
        ReloadDiagnostics.frame();
        acquired = false;
        // The game loop never returns to the browser's event loop on its own: suspend this fiber so the page can paint,
        // take screenshots and deliver input (setTimeout-backed). Other fibers (section meshing) run here too.
        try { Thread.sleep(1); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    @Override public void close() { closed = true; acquired = false; }
}
