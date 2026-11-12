package web.shim;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceLimits;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.backend.api.GpuSurfaceBackend;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * WebGPU device backend, wrapped by the game's {@code FrontendGpuDevice} (validation, NativeImage uploads, uniform names).
 * Phase 3 state: buffers, textures, samplers and the command encoder are CPU-resident; pipelines and timestamp queries
 * throw until shader translation and the GPUDevice mirror land.
 */
public final class WebGpuDevice implements GpuDeviceBackend {
    private final DeviceInfo info = new DeviceInfo(
        "WebGPU", "Browser", "WebGPU", true, "WebGPU", 1.0f,
        new DeviceLimits(16, 256, 8192, 1L << 30, 0, 8, 0),
        new DeviceFeatures(false, false, false, false, false, false, false, false),
        Set.of(), new HintsAndWorkarounds(false, false, false, false), DeviceType.OTHER);

    private static UnsupportedOperationException todo(String what) {
        return new UnsupportedOperationException("WebGPU device: " + what + " not implemented yet");
    }

    @Override public DeviceInfo getDeviceInfo() { return info; }
    @Override public List<String> getLastDebugMessages() { return List.of(); }
    @Override public boolean isDebuggingEnabled() { return false; }
    @Override public long getTimestampCalibrationOffset() { return 0L; }
    @Override public void close() {}

    @Override public GpuSampler createSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
        return new Sampler(u, v, min, mag, anisotropy, maxLod);
    }

    @Override public GpuSurfaceBackend createSurface(long window, BooleanSupplier iconified) { return new WebGpuSurface(iconified); }
    @Override public CommandEncoderBackend createCommandEncoder() { return new WebGpuCommandEncoder(); }
    @Override public GpuTexture createTexture(String label, int usage, GpuFormat f, int w, int h, int depth, int mips) {
        return new WebGpuTexture(label, usage, f, w, h, depth, mips);
    }
    @Override public GpuTextureView createTextureView(GpuTexture t, int baseMip, int mips) { return new WebGpuTextureView((WebGpuTexture) t, baseMip, mips); }
    @Override public GpuBuffer createBuffer(Supplier<String> label, int usage, long size) { return new WebGpuBuffer(label, usage, size); }
    @Override public GpuBuffer createBuffer(Supplier<String> label, int usage, ByteBuffer data) { return new WebGpuBuffer(label, usage, data); }
    @Override public BackendRenderPipeline.Pending compilePipeline(BackendRenderPipeline.CreateInfo info) {
        WebGpuRenderPipeline pipeline = new WebGpuRenderPipeline(info);
        return () -> pipeline;
    }
    @Override public GpuQueryPool createTimestampQueryPool(int count) { return new WebGpuQueryPool(count); }

    static final class Sampler implements GpuSampler {
        private final AddressMode u, v;
        private final FilterMode min, mag;
        private final int anisotropy;
        private final OptionalDouble maxLod;
        private boolean closed;
        private String key;

        Sampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
            this.u = u; this.v = v; this.min = min; this.mag = mag; this.anisotropy = anisotropy; this.maxLod = maxLod;
        }

        private static String mode(AddressMode m) { return m == AddressMode.REPEAT ? "repeat" : "clamp-to-edge"; }
        private static String filter(FilterMode f) { return f == FilterMode.LINEAR ? "linear" : "nearest"; }

        /** Host cache key of the GPUSampler for this configuration (created on first use). */
        String hostKey() {
            if (key == null) key = WebHost.samplerGet(mode(u), mode(v), filter(min), filter(mag), anisotropy, maxLod.isPresent() ? maxLod.getAsDouble() : -1);
            return key;
        }

        @Override public AddressMode getAddressModeU() { return u; }
        @Override public AddressMode getAddressModeV() { return v; }
        @Override public FilterMode getMinFilter() { return min; }
        @Override public FilterMode getMagFilter() { return mag; }
        @Override public int getMaxAnisotropy() { return anisotropy; }
        @Override public OptionalDouble getMaxLod() { return maxLod; }
        @Override public boolean isClosed() { return closed; }
        @Override public void close() { closed = true; }
    }
}
