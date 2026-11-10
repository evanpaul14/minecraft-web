package web.shim;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.NonWritableChannelException;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Set;

/** Files that come from the page (drops, pack imports) and whole-file byte channels for {@code Files.newByteChannel}. */
public final class WebFiles {
    private WebFiles() {}

    /** Minecraft's resource pack folder under the harness's --gameDir. */
    static final String RESOURCE_PACKS = "/game/resourcepacks";

    /** Writes a file handed over by the page (WebHost.takeFile) into dir under a safe, free name; null if it failed. */
    static Path receive(String dir, String name, int id) {
        byte[] bytes = WebHost.takeFile(id).copyToJavaArray();
        String safe = name == null ? "" : name.replaceAll("[/\\\\:*?\"<>|\\x00-\\x1f]", "_").trim();
        if (safe.isEmpty() || safe.startsWith(".")) safe = "file" + safe;
        try {
            Path d = Path.of(dir);
            Files.createDirectories(d);
            Path p = d.resolve(safe);
            int dot = safe.lastIndexOf('.');
            String stem = dot > 0 ? safe.substring(0, dot) : safe, ext = dot > 0 ? safe.substring(dot) : "";
            for (int i = 2; Files.exists(p); i++) p = d.resolve(stem + " (" + i + ")" + ext);
            Files.write(p, bytes);
            return p;
        } catch (Exception e) {
            System.out.println("[files] cannot write " + safe + " to " + dir + ": " + e);
            return null;
        }
    }

    /**
     * {@code Files.newByteChannel}: the whole file in memory, written back with {@code Files.write} on close (so persisted paths
     * reach IndexedDB once, complete). Enough for NativeImage.writeToFile (screenshots, world icons) and small reads.
     */
    static SeekableByteChannel open(Path path, Set<?> options) throws IOException {
        boolean write = options.contains(StandardOpenOption.WRITE) || options.contains(StandardOpenOption.APPEND);
        boolean exists = Files.exists(path);
        if (options.contains(StandardOpenOption.CREATE_NEW) && exists) throw new FileAlreadyExistsException(path.toString());
        boolean create = options.contains(StandardOpenOption.CREATE) || options.contains(StandardOpenOption.CREATE_NEW);
        if (!exists && !(write && create)) throw new NoSuchFileException(path.toString());
        byte[] initial = exists && !(write && options.contains(StandardOpenOption.TRUNCATE_EXISTING)) ? Files.readAllBytes(path) : new byte[0];
        Channel c = new Channel(path, initial, write, options.contains(StandardOpenOption.APPEND));
        if (write && !exists) Files.write(path, new byte[0]); // created on open, like the real thing
        return c;
    }

    private static final class Channel implements SeekableByteChannel {
        private final Path path;
        private final boolean writable, append;
        private byte[] data;
        private int size, pos;
        private boolean open = true, dirty;

        Channel(Path path, byte[] initial, boolean writable, boolean append) {
            this.path = path; this.writable = writable; this.append = append;
            data = initial; size = initial.length;
            if (append) pos = size;
        }

        private void check() throws IOException { if (!open) throw new ClosedChannelException(); }

        @Override public int read(ByteBuffer dst) throws IOException {
            check();
            if (pos >= size) return -1;
            int n = Math.min(dst.remaining(), size - pos);
            dst.put(data, pos, n);
            pos += n;
            return n;
        }

        @Override public int write(ByteBuffer src) throws IOException {
            check();
            if (!writable) throw new NonWritableChannelException();
            if (append) pos = size;
            int n = src.remaining();
            if (pos + n > data.length) data = Arrays.copyOf(data, Math.max(pos + n, data.length * 2 + 64));
            src.get(data, pos, n);
            pos += n;
            size = Math.max(size, pos);
            dirty = true;
            return n;
        }

        @Override public long position() throws IOException { check(); return pos; }
        @Override public SeekableByteChannel position(long p) throws IOException { check(); pos = (int) p; return this; }
        @Override public long size() throws IOException { check(); return size; }
        @Override public SeekableByteChannel truncate(long s) throws IOException {
            check();
            if (!writable) throw new NonWritableChannelException();
            if (s < size) { size = (int) s; dirty = true; }
            pos = Math.min(pos, size);
            return this;
        }
        @Override public boolean isOpen() { return open; }
        @Override public void close() throws IOException {
            if (!open) return;
            open = false;
            if (dirty) Files.write(path, Arrays.copyOf(data, size));
        }
    }
}
