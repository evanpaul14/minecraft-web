package web.shim;

import java.io.IOException;
import org.teavm.runtime.fs.VirtualFile;
import org.teavm.runtime.fs.VirtualFileAccessor;
import org.teavm.runtime.fs.VirtualFileSystem;

/**
 * TeaVM's in-memory file system with write-through to IndexedDB for persisted paths ({@link Persist#persisted}): a file is put
 * when an accessor that wrote to it closes, or when it is created or moved into place (Files.move uses {@link VirtualFile#adopt});
 * deletes remove the key, or every key under a deleted directory.
 */
final class PersistentFileSystem implements VirtualFileSystem {
    private final VirtualFileSystem inner;

    PersistentFileSystem(VirtualFileSystem inner) { this.inner = inner; }

    @Override public String getUserDir() { return inner.getUserDir(); }
    @Override public boolean isWindows() { return inner.isWindows(); }
    @Override public boolean isCaseSensitive() { return inner.isCaseSensitive(); }
    @Override public String canonicalize(String path) { return inner.canonicalize(path); }
    @Override public String[] getRoots() { return inner.getRoots(); }

    @Override
    public VirtualFile getFile(String path) {
        VirtualFile f = inner.getFile(path);
        return f == null ? null : new PFile(f, normalize(path));
    }

    private String normalize(String path) {
        if (!path.startsWith("/")) {
            String dir = inner.getUserDir();
            path = (dir.endsWith("/") ? dir : dir + "/") + path;
        }
        if (path.indexOf("//") < 0 && path.indexOf("/.") < 0 && (path.length() == 1 || !path.endsWith("/"))) return path;
        java.util.ArrayList<String> parts = new java.util.ArrayList<>();
        for (String s : path.split("/")) {
            if (s.isEmpty() || s.equals(".")) continue;
            if (s.equals("..")) { if (!parts.isEmpty()) parts.remove(parts.size() - 1); } else parts.add(s);
        }
        return "/" + String.join("/", parts);
    }

    private byte[] readAll(String path) throws IOException {
        VirtualFileAccessor a = inner.getFile(path).createAccessor(true, false, false);
        try {
            byte[] b = new byte[a.size()];
            a.seek(0);
            int off = 0;
            while (off < b.length) {
                int n = a.read(b, off, b.length - off);
                if (n <= 0) break;
                off += n;
            }
            return off == b.length ? b : java.util.Arrays.copyOf(b, off);
        } finally {
            a.close();
        }
    }

    private void putFile(String path) {
        try {
            Persist.put("vfs:" + path, readAll(path));
        } catch (Throwable t) {
            System.out.println("[persist] cannot read " + path + ": " + t);
        }
    }

    private final class PFile implements VirtualFile {
        final VirtualFile f;
        final String path;

        PFile(VirtualFile f, String path) { this.f = f; this.path = path; }

        private String child(String name) { return path.endsWith("/") ? path + name : path + "/" + name; }

        @Override public String getName() { return f.getName(); }
        @Override public boolean isDirectory() { return f.isDirectory(); }
        @Override public boolean isFile() { return f.isFile(); }
        @Override public boolean exists() { return f.exists(); }
        @Override public String[] listFiles() { return f.listFiles(); }
        @Override public boolean canRead() { return f.canRead(); }
        @Override public boolean canWrite() { return f.canWrite(); }
        @Override public long lastModified() { return f.lastModified(); }
        @Override public boolean setLastModified(long t) { return f.setLastModified(t); }
        @Override public boolean setReadOnly(boolean r) { return f.setReadOnly(r); }
        @Override public int length() { return f.length(); }
        @Override public boolean createDirectory(String name) { return f.createDirectory(name); }

        @Override
        public VirtualFileAccessor createAccessor(boolean readable, boolean writable, boolean append) {
            VirtualFileAccessor a = f.createAccessor(readable, writable, append);
            // A writable, non-append accessor may truncate: that alone changes the file.
            return a != null && writable && Persist.persisted(path) ? new PAccessor(a, path, !append) : a;
        }

        @Override
        public boolean createFile(String name) throws IOException {
            boolean ok = f.createFile(name);
            String p = child(name);
            if (ok && Persist.persisted(p)) Persist.put("vfs:" + p, new byte[0]);
            return ok;
        }

        @Override
        public boolean delete() {
            boolean dir = f.isDirectory();
            boolean ok = f.delete();
            if (ok && dir && (path + "/").startsWith(Persist.SAVES)) Persist.deleteDir(path);
            else if (ok && Persist.persisted(path)) Persist.delete(path);
            return ok;
        }

        @Override
        public boolean adopt(VirtualFile file, String name) {
            PFile src = file instanceof PFile ? (PFile) file : null;
            boolean dir = file.isDirectory();
            boolean ok = f.adopt(src != null ? src.f : file, name);
            if (!ok) return false;
            String target = child(name);
            if (src != null && !src.path.equals(target)) {
                if (dir && (src.path + "/").startsWith(Persist.SAVES)) Persist.deleteDir(src.path);
                else if (Persist.persisted(src.path)) Persist.delete(src.path);
            }
            if (Persist.persisted(target)) {
                if (dir) System.out.println("[persist] directory moved to " + target + ": its files are not persisted until rewritten");
                else putFile(target);
            }
            return true;
        }
    }

    /** Puts the whole file when it is closed after a write. */
    private final class PAccessor implements VirtualFileAccessor {
        private final VirtualFileAccessor a;
        private final String path;
        private boolean dirty, closed;

        PAccessor(VirtualFileAccessor a, String path, boolean dirty) { this.a = a; this.path = path; this.dirty = dirty; }

        @Override public int read(byte[] b, int off, int n) throws IOException { return a.read(b, off, n); }
        @Override public void write(byte[] b, int off, int n) throws IOException { a.write(b, off, n); dirty = true; }
        @Override public int tell() throws IOException { return a.tell(); }
        @Override public void seek(int t) throws IOException { a.seek(t); }
        @Override public void skip(int n) throws IOException { a.skip(n); }
        @Override public int size() throws IOException { return a.size(); }
        @Override public void resize(int s) throws IOException { a.resize(s); dirty = true; }
        @Override public void flush() throws IOException { a.flush(); }

        @Override
        public void close() throws IOException {
            a.close();
            if (closed) return;
            closed = true;
            if (dirty) putFile(path);
        }
    }
}
