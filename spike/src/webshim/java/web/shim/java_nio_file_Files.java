package web.shim;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class java_nio_file_Files {
    private java_nio_file_Files() {}
    public static Object getFileStore(Path path) throws IOException { throw new IOException("no file stores on the web"); }
    public static Path createLink(Path link, Path existing) throws IOException { throw new IOException("hard links are unavailable on the web"); }
    public static java.util.Set<Object> getPosixFilePermissions(Path path, java.nio.file.LinkOption[] options) { throw new UnsupportedOperationException("POSIX permissions are unavailable on the web"); }
    public static Path setPosixFilePermissions(Path path, java.util.Set<?> perms) { throw new UnsupportedOperationException("POSIX permissions are unavailable on the web"); }
    public static java.nio.channels.SeekableByteChannel newByteChannel(Path path, java.util.Set<?> options, java.nio.file.attribute.FileAttribute<?>[] attrs) throws IOException {
        throw new IOException("byte channels are not implemented on the web yet");
    }

    /** Null is the documented answer for an unsupported view. */
    public static Object getFileAttributeView(Path path, Class<?> type, java.nio.file.LinkOption[] options) { return null; }

    public static String probeContentType(Path path) { return null; }

    // ---- FileChannel memory files (region files) live outside TeaVM's file system; these calls must see them too. --------
    // RegionFileStorage checks Files.isRegularFile before opening a region for reading: without this, every saved region
    // looked missing (chunks regenerated) and the cached "absent" region then failed to save. Calls from web.shim and
    // org.teavm classes are not redirected, so the Files calls below reach the originals.

    private static String key(Path p) { return p.toAbsolutePath().normalize().toString(); }
    private static boolean inMemory(Path p) { return FileChannel.webMemoryFileSize(key(p)) >= 0; }

    public static boolean override_exists(Path p, LinkOption[] options) { return inMemory(p) || Files.exists(p, options); }
    public static boolean override_notExists(Path p, LinkOption[] options) { return !inMemory(p) && Files.notExists(p, options); }
    public static boolean override_isRegularFile(Path p, LinkOption[] options) { return inMemory(p) || Files.isRegularFile(p, options); }

    public static long override_size(Path p) throws IOException {
        long n = FileChannel.webMemoryFileSize(key(p));
        return n >= 0 ? n : Files.size(p);
    }

    public static boolean override_deleteIfExists(Path p) throws IOException {
        boolean mem = deleteMemory(p);
        return Files.deleteIfExists(p) || mem;
    }

    public static void override_delete(Path p) throws IOException {
        if (deleteMemory(p)) { Files.deleteIfExists(p); return; }
        Files.delete(p);
    }

    private static boolean deleteMemory(Path p) {
        String k = key(p);
        if (!FileChannel.webDeleteMemoryFile(k)) return false;
        if (Persist.persisted(k)) Persist.delete(k);
        return true;
    }
}
