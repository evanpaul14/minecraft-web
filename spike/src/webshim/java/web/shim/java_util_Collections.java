package web.shim;

import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/** Snapshots instead of live views (callers use these on freshly built, never-mutated collections). */
public final class java_util_Collections {
    private java_util_Collections() {}
    public static <K, V> SortedMap<K, V> unmodifiableSortedMap(SortedMap<K, ? extends V> m) { return new TreeMap<K, V>(m); }
    public static <T> SortedSet<T> unmodifiableSortedSet(SortedSet<T> s) { return new TreeSet<T>(s); }
}
