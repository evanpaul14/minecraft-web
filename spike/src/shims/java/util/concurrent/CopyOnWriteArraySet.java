package java.util.concurrent;

import java.util.Collection;
import java.util.LinkedHashSet;

/** Web shim: single thread, so an insertion-ordered set (iteration after mutation is not snapshot-safe). */
public class CopyOnWriteArraySet<E> extends LinkedHashSet<E> {
    public CopyOnWriteArraySet() {}
    public CopyOnWriteArraySet(Collection<? extends E> c) { super(c); }
}
