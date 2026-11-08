package web.shim;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.WebArrayDeque;

/** Every {@code new ArrayDeque(...)} in game and library code builds a {@link WebArrayDeque} (TeaVM's iterator remove is broken). */
public final class java_util_ArrayDeque {
    private java_util_ArrayDeque() {}

    public static ArrayDeque<?> override__new() { return WebArrayDeque.create(); }
    public static ArrayDeque<?> override__new(int numElements) { return WebArrayDeque.create(numElements); }
    public static ArrayDeque<?> override__new(Collection<?> c) { return WebArrayDeque.create(c); }
}
