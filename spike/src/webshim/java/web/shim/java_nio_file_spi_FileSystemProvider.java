package web.shim;

import java.io.IOException;
import java.net.URI;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.spi.FileSystemProvider;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The browser has no zip/jar file system. vanilla's Util looks up the "jar" provider in its static
 * initializer; supply a placeholder that fails on use. Packs are read through the virtual filesystem instead.
 */
public final class java_nio_file_spi_FileSystemProvider {
    private java_nio_file_spi_FileSystemProvider() {}

    private static List<FileSystemProvider> providers;

    public static List<FileSystemProvider> override_installedProviders() {
        if (providers == null) providers = List.of(new JarStub());
        return providers;
    }

    static final class JarStub extends FileSystemProvider {
        private static UnsupportedOperationException no() { return new UnsupportedOperationException("jar file system"); }
        @Override public String getScheme() { return "jar"; }
        @Override public FileSystem newFileSystem(URI uri, Map<String, ?> env) { throw no(); }
        @Override public FileSystem newFileSystem(Path path, Map<String, ?> env) { throw no(); }
        @Override public FileSystem getFileSystem(URI uri) { throw no(); }
        @Override public Path getPath(URI uri) { throw no(); }
        @Override public SeekableByteChannel newByteChannel(Path p, Set<? extends OpenOption> o, FileAttribute<?>... a) { throw no(); }
        @Override public DirectoryStream<Path> newDirectoryStream(Path d, DirectoryStream.Filter<? super Path> f) { throw no(); }
        @Override public void createDirectory(Path d, FileAttribute<?>... a) { throw no(); }
        @Override public void delete(Path p) { throw no(); }
        @Override public void copy(Path s, Path t, CopyOption... o) { throw no(); }
        @Override public void move(Path s, Path t, CopyOption... o) { throw no(); }
        @Override public boolean isSameFile(Path a, Path b) { throw no(); }
        @Override public boolean isHidden(Path p) { throw no(); }
        @Override public FileStore getFileStore(Path p) { throw no(); }
        @Override public void checkAccess(Path p, AccessMode... m) { throw no(); }
        @Override public <V extends FileAttributeView> V getFileAttributeView(Path p, Class<V> t, LinkOption... o) { throw no(); }
        @Override public <A extends BasicFileAttributes> A readAttributes(Path p, Class<A> t, LinkOption... o) { throw no(); }
        @Override public Map<String, Object> readAttributes(Path p, String a, LinkOption... o) { throw no(); }
        @Override public void setAttribute(Path p, String a, Object v, LinkOption... o) { throw no(); }
    }
}
