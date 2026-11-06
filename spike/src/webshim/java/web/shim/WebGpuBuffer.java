package web.shim;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.function.Supplier;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * Heap buffer with a lazily created GPUBuffer mirror. Java holds the bytes; every CPU write extends a dirty range and
 * {@link #sync} uploads just that range before the buffer is used by a draw.
 */
public final class WebGpuBuffer implements GpuBuffer {
    /** Buffers made by transient memory live for one frame; their GPU mirrors are released when the frame is presented. */
    private static final ArrayList<WebGpuBuffer> TRANSIENT = new ArrayList<>();

    private final Supplier<String> label;
    private final int usage;
    private final ByteBuffer data;
    private boolean closed;
    private int gpuId = -2;                 // -2 not created, -1 no GPU, >= 0 host handle
    private int dirtyLo, dirtyHi;           // [lo, hi) not yet uploaded; empty when lo >= hi

    public WebGpuBuffer(Supplier<String> label, int usage, long size) {
        this.label = label;
        this.usage = usage;
        this.data = ByteBuffer.allocate((int) size).order(ByteOrder.nativeOrder());
        dirtyLo = 0;
        dirtyHi = (int) size;
    }

    public WebGpuBuffer(Supplier<String> label, int usage, ByteBuffer src) {
        this(label, usage, src.remaining());
        data.put(src.duplicate());
        data.clear();
    }

    static WebGpuBuffer transientBuffer(Supplier<String> label, int usage, long size) {
        WebGpuBuffer b = new WebGpuBuffer(label, usage, size);
        TRANSIENT.add(b);
        return b;
    }

    /** Releases the GPU side of every transient buffer made since the last call. */
    static void endFrame() {
        for (WebGpuBuffer b : TRANSIENT) b.release();
        TRANSIENT.clear();
    }

    public ByteBuffer bytes() { return data; }
    public String label() { return label.get(); }

    /** Records that [offset, offset + length) changed on the CPU side. */
    public void markDirty(long offset, long length) {
        int lo = (int) offset, hi = (int) Math.min(data.capacity(), offset + length);
        if (dirtyLo >= dirtyHi) { dirtyLo = lo; dirtyHi = hi; }
        else { dirtyLo = Math.min(dirtyLo, lo); dirtyHi = Math.max(dirtyHi, hi); }
    }

    /** Creates the GPUBuffer on first use and uploads the dirty range. Returns the host handle, or -1. */
    public int sync() {
        if (closed) return -1;
        if (gpuId == -2) {
            gpuId = WebHost.bufCreate(data.capacity(), label.get());
            dirtyLo = 0;
            dirtyHi = data.capacity();
        }
        if (gpuId >= 0 && dirtyLo < dirtyHi) {
            int lo = dirtyLo & ~3, hi = Math.min((dirtyHi + 3) & ~3, (data.capacity() + 3) & ~3);
            byte[] tmp = new byte[hi - lo];
            System.arraycopy(data.array(), lo, tmp, 0, Math.min(hi, data.capacity()) - lo);
            WebHost.bufWrite(gpuId, lo, Int8Array.copyFromJavaArray(tmp));
            dirtyLo = dirtyHi = 0;
        }
        return gpuId;
    }

    private void release() {
        if (gpuId >= 0) WebHost.bufDestroy(gpuId);
        gpuId = -2;
        dirtyLo = 0;
        dirtyHi = data.capacity();
    }

    @Override public long size() { return data.capacity(); }
    @Override public int usage() { return usage; }
    @Override public boolean isClosed() { return closed; }
    @Override public void close() {
        if (!closed) release();
        closed = true;
    }

    @Override public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
        ByteBuffer view = data.duplicate().order(ByteOrder.nativeOrder());
        view.position((int) offset).limit((int) (offset + length));
        if (write) markDirty(offset, length);
        return new GpuBufferSlice.MappedView(new GpuBufferSlice(this, offset, length), view.slice().order(ByteOrder.nativeOrder()),
            () -> { if (write) markDirty(offset, length); });
    }
}
