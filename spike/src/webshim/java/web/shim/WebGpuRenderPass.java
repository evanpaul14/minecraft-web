package web.shim;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.function.Supplier;
import org.lwjgl.PointerBuffer;

/** Placeholder render pass: the load-op clears already ran when it was created; draws are counted and dropped until pipelines exist. */
final class WebGpuRenderPass implements RenderPassBackend {
    int draws;

    @Override public void pushDebugGroup(Supplier<String> label) {}
    @Override public void popDebugGroup() {}
    @Override public void setPipeline(BackendRenderPipeline pipeline) {}
    @Override public void setUniform(int binding, Object value) {}
    @Override public void pushConstants(ByteBuffer data) {}
    @Override public void enableScissor(int x, int y, int w, int h) {}
    @Override public void disableScissor() {}
    @Override public void setVertexBuffer(int slot, GpuBufferSlice slice) {}
    @Override public void setIndexBuffer(com.mojang.renderpearl.api.buffers.GpuBuffer buffer, IndexType type) {}
    @Override public void drawIndexed(int baseVertex, int firstIndex, int count, int instances, int firstInstance) { draws++; }
    @Override public void multiDrawIndexed(IntBuffer a, int b, int c, int d) { draws++; }
    @Override public void multiDrawIndexed(PointerBuffer a, IntBuffer b, IntBuffer c, int d) { draws++; }
    @Override public void drawIndexedIndirect(GpuBufferSlice slice, int count) { draws++; }
    @Override public void draw(int a, int b, int c, int d) { draws++; }
    @Override public void multiDraw(IntBuffer a, int b, int c, int d) { draws++; }
    @Override public void multiDraw(IntBuffer a, IntBuffer b, int c) { draws++; }
    @Override public void drawIndirect(GpuBufferSlice slice, int count) { draws++; }
    @Override public void writeTimestamp(GpuQueryPool pool, int index) {}
}
