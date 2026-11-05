package web.shim;

import com.google.common.collect.MapMaker;

/**
 * Guava's weak-value maps return null from computeIfAbsent under TeaVM (weak references do not behave as the
 * LocalCache expects), which left every ResourceKey null. Values are held strongly instead; nothing relies on
 * collection.
 */
public final class com_google_common_collect_MapMaker {
    private com_google_common_collect_MapMaker() {}
    public static MapMaker override_weakValues(MapMaker self) { return self; }
}
