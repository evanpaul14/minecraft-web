package java.nio.channels;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Web shim: channels are backed by an in-memory store keyed by path (not persistent yet; a real virtual filesystem comes later). */
public abstract class FileChannel implements AutoCloseable {
    public static class MapMode {
        public static final MapMode READ_ONLY = new MapMode("READ_ONLY");
        public static final MapMode READ_WRITE = new MapMode("READ_WRITE");
        public static final MapMode PRIVATE = new MapMode("PRIVATE");
        private final String name;
        private MapMode(String name) { this.name = name; }
        public String toString() { return name; }
    }

    protected FileChannel() {}

    public static FileChannel open(java.nio.file.Path path, java.nio.file.OpenOption... options) throws IOException {
        return MemoryFileChannel.open(path.toAbsolutePath().normalize().toString(), options);
    }

    /** Web-only: absolute paths of channel-backed files under a prefix (world transfer to the server worker). */
    public static java.util.List<String> webMemoryFiles(String prefix) { return MemoryFileChannel.keys(prefix); }
    public static byte[] webReadMemoryFile(String key) { return MemoryFileChannel.read(key); }
    public static void webWriteMemoryFile(String key, byte[] bytes) { MemoryFileChannel.write(key, bytes); }

    public abstract int read(ByteBuffer dst) throws IOException;
    public abstract int write(ByteBuffer src) throws IOException;
    public abstract long position() throws IOException;
    public abstract FileChannel position(long newPosition) throws IOException;
    public abstract long size() throws IOException;
    public abstract FileChannel truncate(long size) throws IOException;
    public abstract void force(boolean metaData) throws IOException;
    public abstract ByteBuffer map(MapMode mode, long position, long size) throws IOException;
    public abstract FileLock lock() throws IOException;
    public abstract FileLock tryLock() throws IOException;
    public abstract int read(ByteBuffer dst, long position) throws IOException;
    public abstract int write(ByteBuffer src, long position) throws IOException;
    public abstract long transferTo(long position, long count, WritableByteChannel target) throws IOException;
    public abstract FileLock lock(long position, long size, boolean shared) throws IOException;
    public abstract FileLock tryLock(long position, long size, boolean shared) throws IOException;
    public abstract void close() throws IOException;
    public abstract boolean isOpen();
}
