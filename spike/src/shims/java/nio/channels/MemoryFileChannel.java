package java.nio.channels;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.OpenOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** Web shim: in-memory file contents shared by every channel opened on the same path. Locks always succeed. */
final class MemoryFileChannel extends FileChannel {
    private static final class Data {
        final String key;
        byte[] buf = new byte[0];
        int size;
        /** Written since the last hand-off to the persistence hook. */
        boolean dirty;
        Data(String key) { this.key = key; }
    }
    private static final Map<String, Data> FILES = new HashMap<>();

    private final Data data;
    private long pos;
    private boolean open = true;
    private final boolean append;

    private MemoryFileChannel(Data data, boolean append) { this.data = data; this.append = append; }

    static FileChannel open(String key, OpenOption... options) throws IOException {
        boolean create = false, createNew = false, truncate = false, append = false;
        for (OpenOption o : options) {
            if (o == StandardOpenOption.CREATE) create = true;
            else if (o == StandardOpenOption.CREATE_NEW) createNew = true;
            else if (o == StandardOpenOption.TRUNCATE_EXISTING) truncate = true;
            else if (o == StandardOpenOption.APPEND) append = true;
        }
        Data d = FILES.get(key);
        if (d != null && createNew) throw new java.nio.file.FileAlreadyExistsException(key);
        if (d == null) {
            if (!create && !createNew) throw new java.nio.file.NoSuchFileException(key); // DirectoryLock.isLocked relies on the type
            d = new Data(key);
            d.dirty = true;
            FILES.put(key, d);
        }
        if (truncate && d.size != 0) { d.size = 0; d.dirty = true; }
        return new MemoryFileChannel(d, append);
    }

    private void ensure(int n) { if (n > data.buf.length) data.buf = Arrays.copyOf(data.buf, Math.max(n, data.buf.length * 2)); }

    public int read(ByteBuffer dst) throws IOException { int n = read(dst, pos); if (n > 0) pos += n; return n; }
    public int read(ByteBuffer dst, long position) throws IOException {
        if (position >= data.size) return -1;
        int n = (int) Math.min(dst.remaining(), data.size - position);
        dst.put(data.buf, (int) position, n);
        return n;
    }
    public int write(ByteBuffer src) throws IOException { if (append) pos = data.size; int n = write(src, pos); pos += n; return n; }
    public int write(ByteBuffer src, long position) throws IOException {
        int n = src.remaining();
        ensure((int) position + n);
        if (position > data.size) Arrays.fill(data.buf, data.size, (int) position, (byte) 0);
        src.get(data.buf, (int) position, n);
        data.size = Math.max(data.size, (int) position + n);
        if (n > 0) data.dirty = true;
        return n;
    }
    public long position() { return pos; }
    public FileChannel position(long p) { pos = p; return this; }
    public long size() { return data.size; }
    public FileChannel truncate(long s) { if (s < data.size) { data.size = (int) s; data.dirty = true; } if (pos > s) pos = s; return this; }
    public void force(boolean metaData) { handOff(data); }
    public ByteBuffer map(MapMode mode, long position, long size) throws IOException { throw new UnsupportedOperationException("FileChannel.map"); }
    public long transferTo(long position, long count, WritableByteChannel target) throws IOException {
        int n = (int) Math.max(0, Math.min(count, data.size - position));
        return n == 0 ? 0 : target.write(ByteBuffer.wrap(data.buf, (int) position, n));
    }
    private static final class MemLock extends FileLock {
        private boolean valid = true;
        public boolean isValid() { return valid; }
        public void release() { valid = false; }
    }
    public FileLock lock() { return new MemLock(); }
    public FileLock tryLock() { return new MemLock(); }
    public FileLock lock(long position, long size, boolean shared) { return new MemLock(); }
    public FileLock tryLock(long position, long size, boolean shared) { return new MemLock(); }
    public void close() { if (open) { open = false; handOff(data); } }
    public boolean isOpen() { return open; }

    static java.util.List<String> keys(String prefix) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String k : FILES.keySet()) if (k.startsWith(prefix)) out.add(k);
        return out;
    }
    static byte[] read(String key) { Data d = FILES.get(key); return d == null ? null : Arrays.copyOf(d.buf, d.size); }
    static void write(String key, byte[] bytes) { Data d = new Data(key); d.buf = bytes.clone(); d.size = bytes.length; FILES.put(key, d); }
    static long size(String key) { Data d = FILES.get(key); return d == null ? -1 : d.size; }
    static boolean delete(String key) { return FILES.remove(key) != null; }
    static void deleteAll(String prefix) { FILES.keySet().removeIf(k -> k.startsWith(prefix)); }
    static void flushAll() { for (Data d : FILES.values()) handOff(d); }
    private static void handOff(Data d) {
        java.util.function.BiConsumer<String, byte[]> hook = webPersistHook;
        if (!d.dirty || hook == null) return;
        d.dirty = false;
        hook.accept(d.key, Arrays.copyOf(d.buf, d.size));
    }
}
