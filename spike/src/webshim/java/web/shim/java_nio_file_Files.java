package web.shim;

import java.io.IOException;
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
}
