package java.nio.channels;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Web shim: channels are backed by an in-memory store keyed by path; persisted through {@link #webPersistHook}. */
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
    /** Web-only: drops the memory files under a prefix (deleted world, or a world the server worker reloads). */
    public static void webDeleteMemoryFiles(String prefix) { MemoryFileChannel.deleteAll(prefix); }
    /**
     * Web-only persistence hook (web.shim.Persist): receives (path, contents) of a memory file written since its last hand-off,
     * when the file is forced or closed, or on {@link #webFlushMemoryFiles()}.
     */
    public static java.util.function.BiConsumer<String, byte[]> webPersistHook;
    public static void webFlushMemoryFiles() { MemoryFileChannel.flushAll(); }
    /** Web-only: size of a memory file, or -1 when there is none (web.shim.java_nio_file_Files). */
    public static long webMemoryFileSize(String key) { return MemoryFileChannel.size(key); }
    /** Web-only: removes one memory file; true if it existed. */
    public static boolean webDeleteMemoryFile(String key) { return MemoryFileChannel.delete(key); }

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
