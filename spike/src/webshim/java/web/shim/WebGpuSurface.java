package web.shim;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Surface over the page canvas's WebGPU context (see {@code surface*} in harness/web-host.js). Phase 3 first cut: the
 * acquire/present state machine is real and the host clears the canvas on present; {@link #blitFromTexture} waits for
 * textures and the command encoder.
 */
public final class WebGpuSurface implements GpuSurface {
    private final BooleanSupplier vsync;
    private Configuration config;
    private boolean acquired, closed;

    WebGpuSurface(BooleanSupplier vsync) { this.vsync = vsync; }

    @Override public void configure(Configuration c) throws SurfaceException {
        if (closed) throw new SurfaceException("surface closed");
        config = c;
        acquired = false;
        WebHost.surfaceConfigure(c.width(), c.height(), c.presentMode().ordinal());
    }

    @Override public Optional<Configuration> currentConfiguration() { return Optional.ofNullable(config); }

    /** WebGPU presents in sync with the display; FIFO is always available, the others are accepted as aliases. */
    @Override public Collection<PresentMode> supportedPresentModes() { return List.of(PresentMode.FIFO); }

    @Override public boolean isSuboptimal() { return false; }
    @Override public boolean isAcquired() { return acquired; }

    @Override public void acquireNextTexture() throws SurfaceException {
        if (config == null) throw new SurfaceException("surface not configured");
        WebHost.surfaceAcquire();
        acquired = true;
    }

    @Override public void blitFromTexture(CommandEncoder encoder, GpuTextureView source) {
        throw new UnsupportedOperationException("WebGPU surface: blitFromTexture not implemented yet");
    }

    @Override public void present() {
        if (!acquired) return;
        WebHost.surfacePresent();
        acquired = false;
    }

    @Override public void close() { closed = true; acquired = false; }
}
