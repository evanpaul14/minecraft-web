package web.shim;

import com.mojang.renderpearl.api.commands.GpuQueryPool;
import java.util.OptionalLong;

/** Timestamp queries are optional diagnostics; every value is "not available". */
final class WebGpuQueryPool implements GpuQueryPool {
    private final int size;
    WebGpuQueryPool(int size) { this.size = size; }
    @Override public int size() { return size; }
    @Override public OptionalLong getValue(int index) { return OptionalLong.empty(); }
    @Override public OptionalLong[] getValues(int start, int count) {
        OptionalLong[] out = new OptionalLong[count];
        java.util.Arrays.fill(out, OptionalLong.empty());
        return out;
    }
    @Override public void close() {}
}
