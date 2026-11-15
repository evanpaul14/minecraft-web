package web.shim;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.JSProperty;
import org.teavm.jso.core.JSArray;
import org.teavm.jso.typedarrays.Int8Array;
import org.teavm.runtime.fs.VirtualFileSystemProvider;

/**
 * Persistent worlds and options. Writes to persisted paths (see {@link #persisted}) go through to IndexedDB (harness/persist.js):
 * files of TeaVM's in-memory file system via {@link PersistentFileSystem}, FileChannel memory files (region files) when they
 * are forced, closed or flushed after a save.
 *
 * <p>Who holds what: the page restores every persisted file-system file at boot (world list, options) but no region files. While a
 * world is open the worker owns it: it loads the world's region files from IndexedDB on 'begin', and every file-system write it
 * makes (level.dat, playerdata, ...) is also sent back to the page ({@code {t:'file', p}}), so the page's copy stays current
 * for the world list and for the next time the world is opened.
 */
public final class Persist {
    private Persist() {}

    static final String SAVES = "/game/saves/";
    private static final String[] FILES = { "/game/options.txt", "/game/servers.dat", "/game/hotbar.nbt",
        "/game/mcweb-skin.rgba", "/game/mcweb-skin.slim" };
    static final String SCREENSHOTS = "/game/screenshots/";
    /** Directory trees persisted as a whole: worlds, user resource packs, screenshots (the page skips these at boot). */
    static final String[] TREES = { SAVES, WebFiles.RESOURCE_PACKS + "/", SCREENSHOTS };

    private static boolean worker;
    /** True while applying files that came from IndexedDB or the other side: those must not be written back. */
    private static int suppress;

    interface Entry extends JSObject {
        @JSProperty String getK();
        @JSProperty Int8Array getB();
    }

    @JSBody(script = "return typeof mcwebPersist !== 'undefined';") private static native boolean available();
    @JSBody(params = {"k", "b"}, script = "mcwebPersist.put(k, b);") private static native void jsPut(String k, Int8Array b);
    @JSBody(params = "k", script = "mcwebPersist.del(k);") private static native void jsDel(String k);
    @JSBody(params = "p", script = "mcwebPersist.delPrefix(p);") private static native void jsDelPrefix(String p);
    @JSBody(script = "return mcwebPersist.takePreloaded();") private static native JSArray<Entry> takePreloaded();

    private static boolean enabled;

    /** First thing in Boot.main, before anything touches the file system (TeaVM's nio file system caches the instance). */
    static void install(boolean isWorker) {
        worker = isWorker;
        enabled = available();
        if (!enabled) { System.out.println("[persist] no mcwebPersist: files are not persisted"); return; }
        VirtualFileSystemProvider.setInstance(new PersistentFileSystem(VirtualFileSystemProvider.getInstance()));
        FileChannel.webPersistHook = (key, bytes) -> { if (persisted(key)) put("chan:" + key, bytes); };
    }

    static boolean persisted(String path) {
        if (path.startsWith(SAVES)) return !path.endsWith("/session.lock");
        for (String t : TREES) if (path.startsWith(t)) return true;
        for (String f : FILES) if (f.equals(path)) return true;
        return false;
    }

    @JSBody(script = "return !!globalThis.mcwebRegionCheck;") private static native boolean regionCheck();
    @JSBody(params = {"b", "i"}, script = "return b[i];") private static native byte jsByte(Int8Array b, int i);

    /** Diagnostics (?regioncheck): the Java copy of a file from JS must equal its bytes; logs the first difference. */
    static void verifyCopy(String key, Int8Array js, byte[] copy) {
        if (!regionCheck() || !key.startsWith("chan:")) return;
        int n = js.getLength();
        if (copy.length != n) { System.out.println("[copycheck] " + key + " length " + copy.length + " != " + n); return; }
        int diffs = 0, first = -1;
        for (int i = 0; i < n; i++) if (copy[i] != jsByte(js, i)) { if (first < 0) first = i; diffs++; }
        System.out.println("[copycheck] " + key + " " + n + " bytes: " + (diffs == 0 ? "identical" : diffs + " differ, first at " + first
            + " (java " + copy[first] + ", js " + jsByte(js, first) + ")"));
    }

    /** Page boot: writes the preloaded files into the file system. */
    static void restore() {
        if (!enabled) return;
        JSArray<Entry> entries = takePreloaded();
        int n = 0;
        long bytes = 0;
        for (int i = 0; i < entries.getLength(); i++) {
            Entry e = entries.get(i);
            byte[] b = e.getB().copyToJavaArray();
            try {
                apply(e.getK(), b);
                n++;
                bytes += b.length;
            } catch (Throwable t) {
                System.out.println("[persist] cannot restore " + e.getK() + ": " + t);
            }
        }
        System.out.println("[persist] restored " + n + " files (" + (bytes / 1024) + " KB)");
    }

    /**
     * Applies one file without writing it back: {@code vfs:<path>} / {@code chan:<path>} (contents), {@code del:<path>} (a file
     * was deleted), {@code delp:<dir>} (a directory was deleted, with everything under it).
     */
    static void apply(String spec, byte[] bytes) throws java.io.IOException {
        suppress++;
        try {
            if (spec.startsWith("chan:")) {
                FileChannel.webWriteMemoryFile(spec.substring(5), bytes);
            } else if (spec.startsWith("vfs:")) {
                Path p = Path.of(spec.substring(4));
                // TeaVM's createDirectories throws FileAlreadyExistsException for the game root itself (/game), which broke
                // restoring files directly under it (servers.dat).
                try { Files.createDirectories(p.getParent()); } catch (java.nio.file.FileAlreadyExistsException ignored) {}
                Files.write(p, bytes);
            } else if (spec.startsWith("del:")) {
                Files.deleteIfExists(Path.of(spec.substring(4)));
            } else if (spec.startsWith("delp:")) {
                wipe(spec.substring(5));
            }
        } finally {
            suppress--;
        }
    }

    /** Removes a directory tree and its memory files locally, without touching IndexedDB (the worker's 'begin'). */
    static void wipe(String dir) {
        suppress++;
        try {
            deleteTree(new java.io.File(dir));
            FileChannel.webDeleteMemoryFiles(dir.endsWith("/") ? dir : dir + "/");
        } finally {
            suppress--;
        }
    }

    private static void deleteTree(java.io.File f) {
        java.io.File[] children = f.listFiles();
        if (children != null) for (java.io.File c : children) deleteTree(c);
        f.delete();
    }

    /** The worker's saves: pushes region files written since the last flush. */
    static void flushChannels() {
        if (enabled) FileChannel.webFlushMemoryFiles();
    }

    // ---- write-through, called by PersistentFileSystem and the FileChannel hook -------------------------------------------

    static void put(String key, byte[] bytes) {
        if (suppress > 0) return;
        Int8Array b = Int8Array.copyFromJavaArray(bytes);
        jsPut(key, b);
        if (!worker && bytes.length > 0 && key.startsWith("vfs:" + SCREENSHOTS) && key.endsWith(".png")) WebHost.screenshotSaved(key.substring(4 + SCREENSHOTS.length()), b);
        // Keep the page's copy of the world current (region files stay in the worker and IndexedDB).
        if (worker && !key.endsWith(".mca")) WebNet.sendFile(key, b);
    }

    static void delete(String path) {
        if (suppress > 0) return;
        jsDel("vfs:" + path);
        jsDel("chan:" + path);
        if (worker) WebNet.sendFile("del:" + path, new Int8Array(0));
    }

    /** True for a directory inside one of the persisted trees, whose files are keyed individually. */
    static boolean persistedTree(String dir) {
        String d = dir.endsWith("/") ? dir : dir + "/";
        for (String t : TREES) if (d.startsWith(t)) return true;
        return false;
    }

    static void deleteDir(String dir) {
        String prefix = dir.endsWith("/") ? dir : dir + "/";
        // Region files live outside the file system, so a deleted world must also drop its memory files.
        FileChannel.webDeleteMemoryFiles(prefix);
        if (suppress > 0) return;
        jsDelPrefix("vfs:" + prefix);
        jsDelPrefix("chan:" + prefix);
        if (worker) WebNet.sendFile("delp:" + dir, new Int8Array(0));
    }
}
