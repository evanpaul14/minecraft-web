package web.shim;

/**
 * BufferBuilder's private vertex-attribute helpers, each with one {@link NativeHeap} block lookup instead of one per value
 * (vanilla goes through MemoryUtil.memPutFloat/memPutByte/memPutInt per component). Same bytes as vanilla on a
 * little-endian platform, which the emulated heap is. Entity models and block meshes write every vertex through these
 * (from BufferBuilder.addVertex(11 args) and the setters).
 */
public final class com_mojang_blaze3d_vertex_BufferBuilder {
    private com_mojang_blaze3d_vertex_BufferBuilder() {}

    public static void override_putVec3f(long address, float x, float y, float z) {
        NativeHeap.putFloat3(address, x, y, z);
    }

    public static void override_putNormals(long address, float x, float y, float z) {
        NativeHeap.putBytes3(address, normal(x), normal(y), normal(z));
    }

    /** vanilla normalIntValue: (byte) ((int) (Mth.clamp(v, -1, 1) * 127) & 255); NaN gives 0 as there. */
    private static byte normal(float v) {
        float c = v < -1f ? -1f : Math.min(v, 1f);
        return (byte) (int) (c * 127f);
    }

    public static void override_putPackedUv(long address, int packed) {
        NativeHeap.putIntAt(NativeHeap.block(address), NativeHeap.off(address), packed);
    }

    public static void override_putRgba(long address, int argb) {
        NativeHeap.putIntAt(NativeHeap.block(address), NativeHeap.off(address), net.minecraft.util.ARGB.toABGR(argb));
    }
}
