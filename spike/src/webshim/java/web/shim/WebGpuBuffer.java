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
 *
 * <p>GPU-resident buffers ({@link #gpuOnly()}): large buffers the game can never map (no MAP_READ/MAP_WRITE usage), created
 * without contents, keep no Java copy: the terrain uber buffers (3 x 128-160 MB) are written only by copies from the
 * staging buffer and by heap-to-heap copies when they grow. Their Java copies were a quarter of the page's GC heap. Writes
 * and copies into them go to the GPU directly (WebGpuCommandEncoder); reading one back on the CPU is not supported.
 */
public final class WebGpuBuffer implements GpuBuffer {
    /** Buffers made by transient memory live for one frame; their GPU mirrors are released when the frame is presented. */
    private static final ArrayList<WebGpuBuffer> TRANSIENT = new ArrayList<>();

    private final Supplier<String> label;
    private final int usage;
    /** Null for GPU-resident buffers. */
    private final ByteBuffer data;
    private final long size;
    /** Buffers at least this large that cannot be mapped stay on the GPU only. */
    private static final long GPU_ONLY_MIN = 1 << 20;
    private boolean closed;
    private int gpuId = -2;                 // -2 not created, -1 no GPU, >= 0 host handle
    private int dirtyLo, dirtyHi;           // [lo, hi) not yet uploaded; empty when lo >= hi

    public WebGpuBuffer(Supplier<String> label, int usage, long size) {
        this(label, usage, size, size >= GPU_ONLY_MIN && (usage & (USAGE_MAP_READ | USAGE_MAP_WRITE)) == 0);
    }

    private WebGpuBuffer(Supplier<String> label, int usage, long size, boolean gpuOnly) {
        this.label = label;
        this.usage = usage;
        this.size = size;
        this.data = gpuOnly ? null : ByteBuffer.allocate((int) size).order(ByteOrder.nativeOrder());
        dirtyLo = 0;
        dirtyHi = gpuOnly ? 0 : (int) size;
    }

    public WebGpuBuffer(Supplier<String> label, int usage, ByteBuffer src) {
        this(label, usage, src.remaining(), false);
        data.put(src.duplicate());
        data.clear();
    }

    static WebGpuBuffer transientBuffer(Supplier<String> label, int usage, long size) {
        WebGpuBuffer b = new WebGpuBuffer(label, usage, size, false);
        TRANSIENT.add(b);
        return b;
    }

    /** Releases the GPU side of every transient buffer made since the last call. */
    static void endFrame() {
        for (WebGpuBuffer b : TRANSIENT) b.release();
        TRANSIENT.clear();
    }

    /** The Java copy of the contents; not available for GPU-resident buffers. */
    public ByteBuffer bytes() {
        if (data == null) throw new UnsupportedOperationException("GPU-resident buffer has no CPU copy: " + label.get());
        return data;
    }

    /** True if the contents live only in the GPUBuffer (see the class comment). */
    public boolean gpuOnly() { return data == null; }
    public String label() { return label.get(); }

    /** Records that [offset, offset + length) changed on the CPU side. */
    public void markDirty(long offset, long length) {
        if (data == null) return;
        int lo = (int) offset, hi = (int) Math.min(data.capacity(), offset + length);
        if (dirtyLo >= dirtyHi) { dirtyLo = lo; dirtyHi = hi; }
        else { dirtyLo = Math.min(dirtyLo, lo); dirtyHi = Math.max(dirtyHi, hi); }
    }

    /** Creates the GPUBuffer on first use and uploads the dirty range. Returns the host handle, or -1. */
    public int sync() {
        if (closed) return -1;
        if (gpuId == -2) {
            gpuId = WebHost.bufCreate((int) size, label.get());
            if (data == null) return gpuId; // a new GPUBuffer is zero-filled, as a fresh Java copy would be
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
        dirtyHi = data == null ? 0 : data.capacity();
    }

    @Override public long size() { return size; }
    @Override public int usage() { return usage; }
    @Override public boolean isClosed() { return closed; }
    @Override public void close() {
        if (!closed) release();
        closed = true;
    }

    @Override public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
        ByteBuffer view = bytes().duplicate().order(ByteOrder.nativeOrder());
        view.position((int) offset).limit((int) (offset + length));
        if (write) markDirty(offset, length);
        return new GpuBufferSlice.MappedView(new GpuBufferSlice(this, offset, length), view.slice().order(ByteOrder.nativeOrder()),
            () -> { if (write) markDirty(offset, length); });
    }
}
