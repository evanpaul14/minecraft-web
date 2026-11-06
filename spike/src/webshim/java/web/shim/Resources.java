package web.shim;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.typedarrays.Int8Array;

/** Classpath resources of the game jar, served by the host page through {@code globalThis.mcwebResource(path)}. */
public final class Resources {
    private Resources() {}

    @JSBody(params = "path", script = "return typeof mcwebResource === 'function' ? (mcwebResource(path) || null) : null;")
    private static native Int8Array lookup(String path);

    @JSBody(script = "return typeof mcwebResourceIndex === 'function' ? (mcwebResourceIndex() || '') : '';")
    private static native String indexText();

    private static java.util.TreeSet<String> index;

    /** Sorted paths of every file in the game jar, without a leading slash. */
    public static synchronized java.util.TreeSet<String> index() {
        if (index == null) {
            index = new java.util.TreeSet<>();
            for (String line : indexText().split("\n")) if (!line.isEmpty()) index.add(line);
        }
        return index;
    }

    public static boolean exists(String path) { return index().contains(path); }

    /** @param name absolute ("/assets/...") or already-relative path */
    public static InputStream open(String name) {
        if (name == null) throw new NullPointerException("name");
        String p = name.startsWith("/") ? name.substring(1) : name;
        Int8Array data = lookup(p);
        return data == null ? null : new ByteArrayInputStream(data.copyToJavaArray());
    }

    /** Resolves a name relative to the package of {@code c}, as {@code Class.getResourceAsStream} does. */
    public static InputStream open(Class<?> c, String name) {
        if (name.startsWith("/")) return open(name);
        String cn = c.getName();
        int i = cn.lastIndexOf('.');
        return open(i < 0 ? name : cn.substring(0, i).replace('.', '/') + "/" + name);
    }
}
