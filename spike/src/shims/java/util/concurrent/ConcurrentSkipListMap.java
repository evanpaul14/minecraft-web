package java.util.concurrent;

import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/** Web shim: single thread, so a TreeMap. Does not implement ConcurrentNavigableMap. */
public class ConcurrentSkipListMap<K, V> extends TreeMap<K, V> implements ConcurrentMap<K, V> {
    public ConcurrentSkipListMap() {}
    public ConcurrentSkipListMap(Comparator<? super K> comparator) { super(comparator); }
    public ConcurrentSkipListMap(Map<? extends K, ? extends V> m) { super(m); }
    public ConcurrentSkipListMap(SortedMap<K, ? extends V> m) { super(m); }

    public V putIfAbsent(K key, V value) {
        V v = get(key);
        if (v == null) put(key, value);
        return v;
    }

    public boolean remove(Object key, Object value) {
        if (containsKey(key) && Objects.equals(get(key), value)) {
            remove(key);
            return true;
        }
        return false;
    }

    public boolean replace(K key, V oldValue, V newValue) {
        if (containsKey(key) && Objects.equals(get(key), oldValue)) {
            put(key, newValue);
            return true;
        }
        return false;
    }

    public V replace(K key, V value) {
        return containsKey(key) ? put(key, value) : null;
    }
}
