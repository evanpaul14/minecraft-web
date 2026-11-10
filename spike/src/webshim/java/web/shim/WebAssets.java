package web.shim;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.JSProperty;
import org.teavm.jso.core.JSArray;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * Assets outside the client jar (harness/assets.js): written under /game/assets/&lt;index key&gt;, which the game reads as its
 * external asset directory. Sounds start as empty placeholders and are fetched on demand: {@link #ensure} before the game opens
 * one (net_minecraft_client_sounds_SoundBufferLibrary), {@link #poll} once per client tick writes what has arrived.
 */
public final class WebAssets {
    private WebAssets() {}

    static final String ROOT = "/game/assets/";
    private static final CompletableFuture<Void> DONE = CompletableFuture.completedFuture(null);
    private static final Set<String> LAZY = new HashSet<>();
    /** Every installed index key ({@code minecraft/sounds.json}, ...), for the vanilla pack's lookups and listings (JarPack). */
    static final java.util.TreeSet<String> KEYS = new java.util.TreeSet<>();
    private static final Map<String, CompletableFuture<Void>> PENDING = new HashMap<>();
    private static final Set<String> DIRS = new HashSet<>();
    private static final String LANG = "minecraft/lang/";
    private static boolean enabled;
    /** The lang file fetch a resource reload must wait for (Minecraft.reloadResourcePacks), or null. */
    private static CompletableFuture<Void> pendingLang;

    interface Entry extends JSObject {
        @JSProperty String getK();
        @JSProperty Int8Array getB();
    }

    @JSBody(script = "return typeof mcwebAssets !== 'undefined';") private static native boolean available();
    @JSBody(script = "return mcwebAssets.takePreloaded();") private static native JSArray<Entry> takePreloaded();
    @JSBody(script = "return mcwebAssets.lazyKeys();") private static native String lazyKeys();
    @JSBody(params = "k", script = "return mcwebAssets.request(k);") private static native boolean request(String k);
    @JSBody(script = "return mcwebAssets.takeReady();") private static native JSArray<Entry> takeReady();

    /** Page boot, after Persist.restore. */
    static void install() {
        if (!available()) return;
        enabled = true;
        Set<String> dirs = DIRS;
        JSArray<Entry> pre = takePreloaded();
        long bytes = 0;
        for (int i = 0; i < pre.getLength(); i++) {
            Entry e = pre.get(i);
            byte[] b = e.getB().copyToJavaArray();
            write(e.getK(), b, dirs);
            KEYS.add(e.getK());
            bytes += b.length;
        }
        String keys = lazyKeys();
        int lazy = 0;
        if (!keys.isEmpty()) {
            byte[] empty = new byte[0];
            for (String k : keys.split("\n")) {
                LAZY.add(k);
                KEYS.add(k);
                write(k, empty, dirs);
                lazy++;
            }
        }
        System.out.println("[assets] " + pre.getLength() + " files (" + (bytes / 1024) + " KB) installed, " + lazy + " sounds on demand");
    }

    private static void write(String key, byte[] b, Set<String> dirs) {
        try {
            Path p = Path.of(ROOT + key);
            if (dirs != null && dirs.add(p.getParent().toString())) Files.createDirectories(p.getParent()); // null: placeholder exists
            Files.write(p, b);
        } catch (Exception e) {
            System.out.println("[assets] cannot write " + key + ": " + e);
        }
    }

    /**
     * Language {@code code} was selected (LanguageManager.setSelected): fetches its lang file unless the game has it (installed,
     * in the jar, or unknown to the asset index); the next resource reload waits for it ({@link #beforeReload}).
     */
    public static void selectLanguage(String code) {
        String key = LANG + code + ".json";
        if (!enabled || KEYS.contains(key) || Resources.exists("assets/" + key)) return;
        if (!request(key)) return; // not in the asset index
        CompletableFuture<Void> f = PENDING.computeIfAbsent(key, k -> new CompletableFuture<>());
        pendingLang = f;
        System.out.println("[assets] fetching " + key);
    }

    /** What a resource reload must wait for first: a lang file still being fetched, or null. */
    public static CompletableFuture<Void> beforeReload() {
        CompletableFuture<Void> f = pendingLang;
        if (f != null && f.isDone()) pendingLang = f = null;
        return f;
    }

    /** Completes once the asset with this index key (e.g. {@code minecraft/sounds/random/click.ogg}) holds its real bytes. */
    public static CompletableFuture<Void> ensure(String key) {
        if (!enabled || !LAZY.contains(key)) return DONE;
        CompletableFuture<Void> f = PENDING.get(key);
        if (f != null) return f;
        if (!request(key)) { LAZY.remove(key); return DONE; }
        f = new CompletableFuture<>();
        PENDING.put(key, f);
        return f;
    }

    /** Client thread, once per tick: installs fetched assets and completes their futures. */
    public static void poll() {
        if (!enabled || PENDING.isEmpty()) return;
        JSArray<Entry> done = takeReady();
        for (int i = 0; i < done.getLength(); i++) {
            Entry e = done.get(i);
            String k = e.getK();
            Int8Array b = e.getB();
            if (b != null) {
                write(k, b.copyToJavaArray(), k.startsWith(LANG) ? DIRS : null);
                if (k.startsWith(LANG)) { KEYS.add(k); System.out.println("[assets] " + k + " installed (" + b.getLength() / 1024 + " KB)"); }
            }
            LAZY.remove(k); // fetched (or failed for good): open the file as it is from now on
            CompletableFuture<Void> f = PENDING.remove(k);
            if (f != null) f.complete(null);
        }
    }
}
