package web.shim;

import java.util.HashMap;
import java.util.Map;

/** Include text keyed by the handle stored in {@code CachedIncludeSource.includeResultPtr}; the native struct it stood for is gone. */
public final class ShaderIncludes {
    private ShaderIncludes() {}

    private static final Map<Long, String> TEXTS = new HashMap<>();
    private static final Map<Long, String> ERRORS = new HashMap<>();
    private static long next = 1;

    public static synchronized long put(String text) { long h = next++; TEXTS.put(h, text); return h; }
    public static synchronized long putError(String message) { long h = next++; ERRORS.put(h, message); return h; }
    public static synchronized String text(long handle) { return TEXTS.get(handle); }
    public static synchronized String error(long handle) { return ERRORS.get(handle); }
    public static synchronized void release(long handle) { TEXTS.remove(handle); ERRORS.remove(handle); }
}
