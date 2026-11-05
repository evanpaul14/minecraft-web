package web.shim;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.device.DeviceFeatures;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceLimits;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.HintsAndWorkarounds;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Phase 3 stub. Device metadata and samplers work so {@code RenderSystem.initRenderer} completes; everything that needs
 * the GPU (buffers, textures, surfaces, pipelines, encoders) throws until the WebGPU implementation lands.
 */
public final class WebGpuDevice implements GpuDevice {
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
    @Override public void close() {}

    @Override public GpuSampler createSampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
        return new Sampler(u, v, min, mag, anisotropy, maxLod);
    }

    @Override public GpuSurface createSurface(long window, BooleanSupplier vsync) { return new WebGpuSurface(vsync); }
    @Override public CommandEncoder createCommandEncoder() { throw todo("createCommandEncoder"); }
    @Override public GpuTexture createTexture(Supplier<String> label, int usage, GpuFormat f, int w, int h, int depth, int mips) { throw todo("createTexture"); }
    @Override public GpuTexture createTexture(String label, int usage, GpuFormat f, int w, int h, int depth, int mips) { throw todo("createTexture"); }
    @Override public GpuTextureView createTextureView(GpuTexture t) { throw todo("createTextureView"); }
    @Override public GpuTextureView createTextureView(GpuTexture t, int baseMip, int mips) { throw todo("createTextureView"); }
    @Override public GpuBuffer createBuffer(Supplier<String> label, int usage, long size) { return new WebGpuBuffer(label, usage, size); }
    @Override public GpuBuffer createBuffer(Supplier<String> label, int usage, ByteBuffer data) { return new WebGpuBuffer(label, usage, data); }
    @Override public CompletableFuture<CompiledRenderPipeline.Pending> compilePipeline(RenderPipeline p, ShaderSource s, Executor e) { throw todo("compilePipeline"); }
    @Override public GpuQueryPool createTimestampQueryPool(int count) { throw todo("createTimestampQueryPool"); }

    private static final class Sampler implements GpuSampler {
        private final AddressMode u, v;
        private final FilterMode min, mag;
        private final int anisotropy;
        private final OptionalDouble maxLod;
        private boolean closed;

        Sampler(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod) {
            this.u = u; this.v = v; this.min = min; this.mag = mag; this.anisotropy = anisotropy; this.maxLod = maxLod;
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
