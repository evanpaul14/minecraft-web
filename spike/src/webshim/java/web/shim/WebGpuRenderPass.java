package web.shim;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.function.Supplier;
import org.lwjgl.PointerBuffer;

/**
 * Forwards state and draws to the host's GPURenderPassEncoder (opened by {@link WebGpuCommandEncoder#createRenderPass}, closed
 * by submitRenderPass). Buffers and textures are synced to the GPU at the moment they are bound, so the data a draw sees is
 * what the CPU wrote before it. Multi and indirect draws are unreachable: the device advertises none of those DeviceFeatures, and the frontend
 * throws (or falls back to plain draws) before calling the backend, so the stubs below fail loudly instead of drawing nothing.
 */
final class WebGpuRenderPass implements RenderPassBackend {
    static WebGpuRenderPass current;

    private final boolean live;
    int draws;

    WebGpuRenderPass(boolean live) {
        this.live = live;
        if (live) current = this;
    }

    void end() {
        if (live) WebHost.passEnd();
        current = null;
    }

    @Override public void pushDebugGroup(Supplier<String> label) {}
    @Override public void popDebugGroup() {}

    @Override public void setPipeline(BackendRenderPipeline pipeline) {
        if (live && pipeline instanceof WebGpuRenderPipeline p && p.hostId >= 0) WebHost.passSetPipeline(p.hostId);
    }

    @Override public void setUniform(int binding, Object value) {
        if (!live) return;
        if (value instanceof GpuBufferSlice s) {
            int id = ((WebGpuBuffer) s.buffer()).sync();
            if (id >= 0) WebHost.passBindBuffer(binding, id, (int) s.offset(), (int) s.length());
        } else if (value instanceof TextureViewAndSampler ts) {
            WebGpuTexture t = (WebGpuTexture) ts.view().texture();
            int id = t.sync();
            if (id >= 0) WebHost.passBindTexture(binding, id, ts.view().baseMipLevel(), ts.view().mipLevels(), ((WebGpuDevice.Sampler) ts.sampler()).hostKey());
        }
    }

    @Override public void pushConstants(ByteBuffer data) {}
    @Override public void enableScissor(int x, int y, int w, int h) { if (live) WebHost.passScissor(x, y, w, h); }
    @Override public void disableScissor() { if (live) WebHost.passScissorOff(); }

    @Override public void setVertexBuffer(int slot, GpuBufferSlice slice) {
        if (!live) return;
        if (slice == null) return; // CloudRenderer binds no vertex buffer (its geometry is generated in the shader)
        int id = ((WebGpuBuffer) slice.buffer()).sync();
        if (id >= 0) WebHost.passSetVertex(slot, id, (int) slice.offset(), (int) slice.length());
    }

    @Override public void setIndexBuffer(GpuBuffer buffer, IndexType type) {
        if (!live) return;
        int id = ((WebGpuBuffer) buffer).sync();
        if (id >= 0) WebHost.passSetIndex(id, type.bytes);
    }

    @Override public void drawIndexed(int count, int instances, int firstIndex, int baseVertex, int firstInstance) {
        draws++;
        if (live) WebHost.passDrawIndexed(count, instances, firstIndex, baseVertex, firstInstance);
    }

    @Override public void draw(int count, int instances, int first, int firstInstance) {
        draws++;
        if (live) WebHost.passDraw(count, instances, first, firstInstance);
    }

    @Override public void multiDrawIndexed(IntBuffer a, int b, int c, int d) { throw unsupported(); }
    @Override public void multiDrawIndexed(PointerBuffer a, IntBuffer b, IntBuffer c, int d) { throw unsupported(); }
    @Override public void drawIndexedIndirect(GpuBufferSlice slice, int count) { throw unsupported(); }
    @Override public void multiDraw(IntBuffer a, int b, int c, int d) { throw unsupported(); }
    @Override public void multiDraw(IntBuffer a, IntBuffer b, int c) { throw unsupported(); }
    @Override public void drawIndirect(GpuBufferSlice slice, int count) { throw unsupported(); }
    private static UnsupportedOperationException unsupported() { return new UnsupportedOperationException("multi/indirect draws are not supported by the WebGPU backend"); }
    @Override public void writeTimestamp(GpuQueryPool pool, int index) {}
}
