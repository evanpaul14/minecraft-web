package web.shim;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.system.MemoryUtil;

/**
 * LWJGL's MemoryUtil without native memory. Constants the JNI layer would report are fixed, and allocation, pointer
 * accessors and buffer views go through {@link NativeHeap}'s emulated address space.
 */
public final class org_lwjgl_system_MemoryUtil {
    private org_lwjgl_system_MemoryUtil() {}

    public static int override_ngetPageSize() { return 65536; }
    public static int override_ngetCacheLineSize() { return 64; }

    // Raw allocation
    public static long override_nmemAlloc(long size) { return NativeHeap.alloc(size); }
    public static long override_nmemCalloc(long num, long size) { return NativeHeap.alloc(num * size); }
    public static void override_nmemFree(long address) { NativeHeap.free(address); }

    private static final MemoryUtil.MemoryAllocator ALLOCATOR = new MemoryUtil.MemoryAllocator() {
        @Override public long getMalloc() { return 0; }
        @Override public long getCalloc() { return 0; }
        @Override public long getRealloc() { return 0; }
        @Override public long getFree() { return 0; }
        @Override public long getAlignedAlloc() { return 0; }
        @Override public long getAlignedFree() { return 0; }
        @Override public long malloc(long size) { return NativeHeap.alloc(size); }
        @Override public long calloc(long num, long size) { return NativeHeap.alloc(num * size); }
        @Override public long realloc(long ptr, long size) { return NativeHeap.realloc(ptr, size); }
        @Override public void free(long ptr) { NativeHeap.free(ptr); }
        @Override public long aligned_alloc(long alignment, long size) { return NativeHeap.alloc(size); }
        @Override public void aligned_free(long ptr) { NativeHeap.free(ptr); }
    };

    public static MemoryUtil.MemoryAllocator override_getAllocator() { return ALLOCATOR; }
    public static MemoryUtil.MemoryAllocator override_getAllocator(boolean debug) { return ALLOCATOR; }

    // Buffer allocation
    public static ByteBuffer override_memAlloc(int size) { return NativeHeap.allocBuffer(size); }
    public static ByteBuffer override_memCalloc(int size) { return NativeHeap.allocBuffer(size); }
    public static IntBuffer override_memAllocInt(int size) { return intView(NativeHeap.allocBuffer(size * 4)); }
    public static void override_memFree(ByteBuffer buf) { NativeHeap.freeBuffer(buf); }
    public static void override_memFree(IntBuffer buf) { if (buf != null) NativeHeap.freeBuffer(INT_BACKING.remove(buf)); }

    // Int views from memAllocInt/memIntBuffer remember the bytes they view, so memByteBuffer(IntBuffer) can return them (an
    // IntBuffer over a ByteBuffer has no accessible array). UnihexProvider uploads every Unifont glyph that way.
    private static final java.util.IdentityHashMap<IntBuffer, ByteBuffer> INT_BACKING = new java.util.IdentityHashMap<>();
    private static IntBuffer intView(ByteBuffer bytes) {
        IntBuffer ints = bytes.asIntBuffer();
        INT_BACKING.put(ints, bytes);
        return ints;
    }

    public static ByteBuffer override_memRealloc(ByteBuffer buf, int size) {
        ByteBuffer out = NativeHeap.allocBuffer(size);
        if (buf != null) {
            int position = Math.min(buf.position(), size);
            ByteBuffer src = buf.duplicate();
            src.clear();
            if (src.capacity() > size) src.limit(size);
            out.put(src);
            out.clear();
            out.position(position); // LWJGL keeps the position (clamped); limit is the new capacity
            NativeHeap.freeBuffer(buf);
        }
        return out;
    }

    // Addresses and views
    public static long override_memAddress(ByteBuffer buf) { return NativeHeap.addressOf(buf); }
    public static ByteBuffer override_memByteBuffer(long address, int size) { return NativeHeap.buffer(address, size); }
    public static IntBuffer override_memIntBuffer(long address, int size) { return NativeHeap.buffer(address, size * 4).asIntBuffer(); }

    public static ByteBuffer override_memSlice(ByteBuffer buf, int offset, int capacity) {
        ByteBuffer d = buf.duplicate();
        d.position(offset).limit(offset + capacity);
        return d.slice().order(java.nio.ByteOrder.LITTLE_ENDIAN);
    }

    /** LWJGL semantics: a byte view of the same memory, from the int buffer's position to its limit. */
    public static ByteBuffer override_memByteBuffer(IntBuffer buf) {
        ByteBuffer bytes = INT_BACKING.get(buf);
        if (bytes == null) throw new UnsupportedOperationException("memByteBuffer(IntBuffer): not from memAllocInt");
        ByteBuffer d = bytes.duplicate();
        d.clear().position(buf.position() * 4).limit(buf.limit() * 4);
        return d.slice().order(java.nio.ByteOrder.LITTLE_ENDIAN);
    }

    // Bulk operations
    public static void override_memCopy(long src, long dst, long bytes) { NativeHeap.copy(src, dst, bytes); }
    public static void override_memCopy(ByteBuffer src, ByteBuffer dst) { dst.put(src.duplicate()); }
    public static void override_memSet(long dst, int value, long bytes) { NativeHeap.set(dst, value, bytes); }

    // Pointer accessors
    public static byte override_memGetByte(long a) { return NativeHeap.getByte(a); }
    public static int override_memGetInt(long a) { return NativeHeap.getInt(a); }
    public static long override_memGetAddress(long a) { return NativeHeap.getLong(a); }
    public static void override_memPutByte(long a, byte v) { NativeHeap.putByte(a, v); }
    public static void override_memPutShort(long a, short v) { NativeHeap.putShort(a, v); }
    public static void override_memPutInt(long a, int v) { NativeHeap.putInt(a, v); }
    public static void override_memPutFloat(long a, float v) { NativeHeap.putFloat(a, v); }

    // Strings
    public static String override_memASCII(long a) { return NativeHeap.asciiZ(a); }
    public static String override_memASCII(long a, int length) { return NativeHeap.ascii(a, length); }
}
