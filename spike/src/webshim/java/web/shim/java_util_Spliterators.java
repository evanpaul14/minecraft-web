package web.shim;

import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.PrimitiveIterator;
import java.util.Spliterator;

public final class java_util_Spliterators {
    private java_util_Spliterators() {}

    public static <T> Spliterator<T> emptySpliterator() { return java.util.Collections.<T>emptyList().spliterator(); }

    public static <T> Iterator<T> iterator(Spliterator<? extends T> spliterator) {
        return new Iterator<T>() {
            private boolean ready;
            private T next;

            @Override public boolean hasNext() {
                if (!ready) spliterator.tryAdvance(t -> { next = t; ready = true; });
                return ready;
            }

            @Override public T next() {
                if (!hasNext()) throw new NoSuchElementException();
                ready = false;
                T t = next;
                next = null;
                return t;
            }
        };
    }

    public static PrimitiveIterator.OfInt iterator(Spliterator.OfInt spliterator) {
        return new PrimitiveIterator.OfInt() {
            private boolean ready;
            private int next;

            @Override public boolean hasNext() {
                if (!ready) spliterator.tryAdvance((java.util.function.IntConsumer) v -> { next = v; ready = true; });
                return ready;
            }

            @Override public int nextInt() {
                if (!hasNext()) throw new NoSuchElementException();
                ready = false;
                return next;
            }
        };
    }
}
