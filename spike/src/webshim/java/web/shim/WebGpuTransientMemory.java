package web.shim;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** Per-allocation heap buffers standing in for the ring buffers of the native backends. Arguments after the first two are hints. */
final class WebGpuTransientMemory implements TransientMemory {
    private static ByteBuffer alloc(long size) { return ByteBuffer.allocate((int) size).order(ByteOrder.nativeOrder()); }

    private GpuBufferSlice slice(int usage, long size) {
        WebGpuBuffer b = WebGpuBuffer.transientBuffer(() -> "transient", usage, size);
        return new GpuBufferSlice(b, 0, size);
    }

    private GpuBufferSlice.MappedView mapped(int usage, long size) {
        GpuBufferSlice s = slice(usage, size);
        return s.map(false, true);
    }

    @Override public ByteBuffer allocateCpu(long size, long alignment, long expected, long count) { return alloc(size); }
    @Override public GpuBufferSlice.MappedView allocateStaging(long size, long alignment, int usage, long expected, long count) {
        return mapped(usage | GpuBuffer.USAGE_COPY_SRC, size);
    }
    @Override public GpuBufferSlice allocateGpu(long size, long alignment, int usage, long expected, long count) { return slice(usage, size); }
    @Override public GpuBufferSlice.MappedView allocateGpuMapped(long size, long alignment, int usage, long expected, long count) {
        return mapped(usage, size);
    }

    private GpuBufferSlice upload(List<ByteBuffer> parts, int usage) {
        long total = 0;
        for (ByteBuffer p : parts) total += p.remaining();
        GpuBufferSlice s = slice(usage, total);
        ByteBuffer dst = ((WebGpuBuffer) s.buffer()).bytes();
        for (ByteBuffer p : parts) dst.put(p.duplicate());
        dst.clear();
        return s;
    }

    @Override public GpuBufferSlice uploadStaging(List<ByteBuffer> parts, long alignment, int usage, long expected, long count) {
        return upload(parts, usage | GpuBuffer.USAGE_COPY_SRC);
    }
    @Override public GpuBufferSlice uploadGpu(List<ByteBuffer> parts, long alignment, int usage, long expected, long count) {
        return upload(parts, usage);
    }
    @Override public List<GpuBufferSlice> multiUploadStaging(List<ByteBuffer> parts, long alignment, int usage) {
        List<GpuBufferSlice> out = new ArrayList<>();
        for (ByteBuffer p : parts) out.add(upload(List.of(p), usage | GpuBuffer.USAGE_COPY_SRC));
        return out;
    }
    @Override public List<GpuBufferSlice> multiUploadGpu(List<ByteBuffer> parts, long alignment, int usage) {
        List<GpuBufferSlice> out = new ArrayList<>();
        for (ByteBuffer p : parts) out.add(upload(List.of(p), usage));
        return out;
    }
}
