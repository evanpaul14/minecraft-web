package web.shim;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Supplier;

/** CPU-resident buffer. Phase 3 mirrors dirty ranges to a GPUBuffer; until then it only holds the bytes. */
public final class WebGpuBuffer implements GpuBuffer {
    private final Supplier<String> label;
    private final int usage;
    private final ByteBuffer data;
    private boolean closed;

    public WebGpuBuffer(Supplier<String> label, int usage, long size) {
        this.label = label;
        this.usage = usage;
        this.data = ByteBuffer.allocate((int) size).order(ByteOrder.nativeOrder());
    }

    public WebGpuBuffer(Supplier<String> label, int usage, ByteBuffer src) {
        this(label, usage, src.remaining());
        data.put(src.duplicate());
        data.clear();
    }

    public ByteBuffer bytes() { return data; }
    public String label() { return label.get(); }

    @Override public long size() { return data.capacity(); }
    @Override public int usage() { return usage; }
    @Override public boolean isClosed() { return closed; }
    @Override public void close() { closed = true; }

    @Override public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
        ByteBuffer view = data.duplicate().order(ByteOrder.nativeOrder());
        view.position((int) offset).limit((int) (offset + length));
        return new GpuBufferSlice.MappedView(new GpuBufferSlice(this, offset, length), view.slice().order(ByteOrder.nativeOrder()), () -> {});
    }
}
