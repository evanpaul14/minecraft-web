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
    /** Window::isIconified (vanilla passes the minimised state here; VSync arrives as the configured present mode). */
    private final BooleanSupplier iconified;
    private GpuSurface.Configuration config;
    private boolean acquired, closed, blitted;
    /** rAF tick at which the last frame was released (VSync pacing in present). */
    private int lastRaf = -1;

    WebGpuSurface(BooleanSupplier iconified) { this.iconified = iconified; }

    @Override public void configure(GpuSurface.Configuration c) throws SurfaceException {
        if (closed) throw new SurfaceException("surface closed");
        config = c;
        acquired = false;
        WebHost.surfaceConfigure(c.width(), c.height(), c.presentMode().ordinal());
    }

    /**
     * The canvas presents at the browser's refresh either way; what differs is whether the frame loop waits for it (see
     * present). Vanilla configures FIFO with VSync on and prefers IMMEDIATE with it off (PresentMode.getSupportedVsyncMode).
     */
    @Override public Collection<GpuSurface.PresentMode> supportedPresentModes() {
        return List.of(GpuSurface.PresentMode.FIFO, GpuSurface.PresentMode.IMMEDIATE);
    }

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
        // take screenshots and deliver input. Other fibers (section meshing) run here too.
        // VSync on: wait for the next requestAnimationFrame tick (the browser's display refresh), so frames follow the display
        // as vanilla's FIFO swap does. At most 100 ms: browsers stop rAF in background tabs, and the client must keep
        // ticking (multiplayer keep-alives). VSync off: a 1 ms yield.
        try {
            if (config.presentMode() == GpuSurface.PresentMode.FIFO) {
                // At most one frame per display refresh, but a frame that ran past a refresh goes on at once instead of
                // waiting for the next one (waiting made every 17-25 ms frame a 33 ms one: VSync gave ~47 fps, run fp4).
                if (WebHost.rafCount() == lastRaf) {
                    long deadline = System.currentTimeMillis() + 100;
                    do { Thread.sleep(1); } while (WebHost.rafCount() == lastRaf && System.currentTimeMillis() < deadline);
                } else {
                    Thread.sleep(1);
                }
                lastRaf = WebHost.rafCount();
            } else {
                Thread.sleep(1);
            }
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    @Override public void close() { closed = true; acquired = false; }
}
