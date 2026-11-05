package web.shim;

import java.util.HashSet;
import java.util.Set;

public final class java_util_concurrent_ConcurrentHashMap {
    private java_util_concurrent_ConcurrentHashMap() {}
    public static <T> Set<T> newKeySet() { return new HashSet<T>(); }
    public static <T> Set<T> newKeySet(int initialCapacity) { return new HashSet<T>(); }
}
