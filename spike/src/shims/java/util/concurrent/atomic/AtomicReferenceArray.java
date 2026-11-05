package java.util.concurrent.atomic;

import java.util.function.BinaryOperator;
import java.util.function.UnaryOperator;

/** Web shim: single thread, plain array. */
public class AtomicReferenceArray<E> implements java.io.Serializable {
    private final E[] array;

    @SuppressWarnings("unchecked")
    public AtomicReferenceArray(int length) { array = (E[]) new Object[length]; }
    public AtomicReferenceArray(E[] a) { array = a.clone(); }

    public final int length() { return array.length; }
    public final E get(int i) { return array[i]; }
    public final void set(int i, E v) { array[i] = v; }
    public final void lazySet(int i, E v) { array[i] = v; }
    public final E getPlain(int i) { return array[i]; }
    public final void setPlain(int i, E v) { array[i] = v; }
    public final E getOpaque(int i) { return array[i]; }
    public final void setOpaque(int i, E v) { array[i] = v; }
    public final E getAcquire(int i) { return array[i]; }
    public final void setRelease(int i, E v) { array[i] = v; }
    public final E getAndSet(int i, E v) { E o = array[i]; array[i] = v; return o; }
    public final boolean compareAndSet(int i, E e, E v) {
        if (array[i] == e) { array[i] = v; return true; }
        return false;
    }
    public final boolean weakCompareAndSet(int i, E e, E v) { return compareAndSet(i, e, v); }
    public final boolean weakCompareAndSetPlain(int i, E e, E v) { return compareAndSet(i, e, v); }
    public final boolean weakCompareAndSetVolatile(int i, E e, E v) { return compareAndSet(i, e, v); }
    public final E compareAndExchange(int i, E e, E v) { E o = array[i]; if (o == e) array[i] = v; return o; }
    public final E getAndUpdate(int i, UnaryOperator<E> f) { E o = array[i]; array[i] = f.apply(o); return o; }
    public final E updateAndGet(int i, UnaryOperator<E> f) { return array[i] = f.apply(array[i]); }
    public final E getAndAccumulate(int i, E x, BinaryOperator<E> f) { E o = array[i]; array[i] = f.apply(o, x); return o; }
    public final E accumulateAndGet(int i, E x, BinaryOperator<E> f) { return array[i] = f.apply(array[i], x); }

    public String toString() { return java.util.Arrays.toString(array); }
}
