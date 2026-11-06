package web.shim;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/**
 * Emulated native memory for the parts of LWJGL's {@code MemoryUtil} the game uses (NativeImage pixels, ByteBufferBuilder,
 * staging buffers). There is no linear-memory pointer to hand out, so an "address" is {@code (blockId << 32) | offset}
 * into a table of Java byte arrays. Pointer arithmetic inside a block keeps working; address 0 stays null.
 * Heap buffers that were not allocated here are registered on demand so {@code memAddress} works for any array-backed buffer.
 */
public final class NativeHeap {
    private NativeHeap() {}

    private static final ArrayList<byte[]> BLOCKS = new ArrayList<>();
    private static final ArrayList<Integer> FREE_IDS = new ArrayList<>();
    private static final IdentityHashMap<byte[], Integer> IDS = new IdentityHashMap<>();

    static {
        BLOCKS.add(null); // id 0 is reserved so address 0 is null
    }

    private static int register(byte[] block) {
        Integer existing = IDS.get(block);
        if (existing != null) return existing;
        int id;
        if (!FREE_IDS.isEmpty()) {
            id = FREE_IDS.remove(FREE_IDS.size() - 1);
            BLOCKS.set(id, block);
        } else {
            id = BLOCKS.size();
            BLOCKS.add(block);
        }
        IDS.put(block, id);
        return id;
    }

    public static long alloc(long size) {
        if (size < 0 || size > Integer.MAX_VALUE) throw new OutOfMemoryError("native alloc " + size);
        return ((long) register(new byte[(int) size])) << 32;
    }

    /** realloc: a new block holding the old contents (address 0 behaves like malloc). */
    public static long realloc(long address, long size) {
        if (address == 0) return alloc(size);
        byte[] old = block(address);
        long out = alloc(size);
        System.arraycopy(old, off(address), block(out), 0, (int) Math.min(size, old.length - off(address)));
        free(address);
        return out;
    }

    public static void free(long address) {
        if (address == 0) return;
        int id = (int) (address >>> 32);
        byte[] block = BLOCKS.get(id);
        if (block == null) return;
        IDS.remove(block);
        BLOCKS.set(id, null);
        FREE_IDS.add(id);
    }

    private static byte[] block(long address) {
        int id = (int) (address >>> 32);
        byte[] b = id > 0 && id < BLOCKS.size() ? BLOCKS.get(id) : null;
        if (b == null) throw new IllegalStateException("dangling native address 0x" + Long.toHexString(address));
        return b;
    }

    private static int off(long address) { return (int) address; }

    public static ByteBuffer buffer(long address, int size) {
        return ByteBuffer.wrap(block(address), off(address), size).slice().order(ByteOrder.LITTLE_ENDIAN);
    }

    /** Allocates a block and returns a buffer spanning all of it (the memAlloc contract). */
    public static ByteBuffer allocBuffer(int size) {
        return buffer(alloc(size), size);
    }

    public static long addressOf(ByteBuffer buf) {
        if (buf == null) return 0;
        if (!buf.hasArray()) throw new UnsupportedOperationException("memAddress of a non-array buffer");
        return (((long) register(buf.array())) << 32) | (buf.arrayOffset() + buf.position());
    }

    public static void freeBuffer(ByteBuffer buf) {
        if (buf == null || !buf.hasArray()) return;
        Integer id = IDS.get(buf.array());
        if (id != null) free(((long) id) << 32);
    }

    public static byte getByte(long a) { return block(a)[off(a)]; }
    public static void putByte(long a, byte v) { block(a)[off(a)] = v; }

    public static short getShort(long a) {
        byte[] b = block(a); int o = off(a);
        return (short) ((b[o] & 0xFF) | (b[o + 1] << 8));
    }

    public static void putShort(long a, short v) {
        byte[] b = block(a); int o = off(a);
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8);
    }

    public static int getInt(long a) {
        byte[] b = block(a); int o = off(a);
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | (b[o + 3] << 24);
    }

    public static void putInt(long a, int v) {
        byte[] b = block(a); int o = off(a);
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }

    public static long getLong(long a) {
        return (getInt(a) & 0xFFFFFFFFL) | (((long) getInt(a + 4)) << 32);
    }

    public static void putLong(long a, long v) {
        putInt(a, (int) v);
        putInt(a + 4, (int) (v >>> 32));
    }

    public static float getFloat(long a) { return Float.intBitsToFloat(getInt(a)); }
    public static void putFloat(long a, float v) { putInt(a, Float.floatToRawIntBits(v)); }

    public static void copy(long src, long dst, long bytes) {
        System.arraycopy(block(src), off(src), block(dst), off(dst), (int) bytes);
    }

    public static void set(long dst, int value, long bytes) {
        byte[] b = block(dst); int o = off(dst);
        java.util.Arrays.fill(b, o, o + (int) bytes, (byte) value);
    }

    public static String ascii(long a, int length) {
        byte[] b = block(a); int o = off(a);
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) sb.append((char) (b[o + i] & 0x7F));
        return sb.toString();
    }

    public static String asciiZ(long a) {
        byte[] b = block(a); int o = off(a);
        int end = o;
        while (end < b.length && b[end] != 0) end++;
        return ascii(a, end - o);
    }
}
