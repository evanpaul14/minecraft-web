package java.util.concurrent.atomic;

import java.util.function.IntBinaryOperator;
import java.util.function.IntUnaryOperator;

/** Web shim: single thread, plain array. */
public class AtomicIntegerArray implements java.io.Serializable {
    private final int[] array;

    public AtomicIntegerArray(int length) { array = new int[length]; }
    public AtomicIntegerArray(int[] a) { array = a.clone(); }

    public final int length() { return array.length; }
    public final int get(int i) { return array[i]; }
    public final void set(int i, int v) { array[i] = v; }
    public final void lazySet(int i, int v) { array[i] = v; }
    public final int getPlain(int i) { return array[i]; }
    public final void setPlain(int i, int v) { array[i] = v; }
    public final int getOpaque(int i) { return array[i]; }
    public final void setOpaque(int i, int v) { array[i] = v; }
    public final int getAcquire(int i) { return array[i]; }
    public final void setRelease(int i, int v) { array[i] = v; }
    public final int getAndSet(int i, int v) { int o = array[i]; array[i] = v; return o; }
    public final boolean compareAndSet(int i, int e, int v) {
        if (array[i] == e) { array[i] = v; return true; }
        return false;
    }
    public final boolean weakCompareAndSet(int i, int e, int v) { return compareAndSet(i, e, v); }
    public final boolean weakCompareAndSetPlain(int i, int e, int v) { return compareAndSet(i, e, v); }
    public final boolean weakCompareAndSetVolatile(int i, int e, int v) { return compareAndSet(i, e, v); }
    public final int compareAndExchange(int i, int e, int v) { int o = array[i]; if (o == e) array[i] = v; return o; }
    public final int getAndUpdate(int i, IntUnaryOperator f) { int o = array[i]; array[i] = f.applyAsInt(o); return o; }
    public final int updateAndGet(int i, IntUnaryOperator f) { return array[i] = f.applyAsInt(array[i]); }
    public final int getAndAccumulate(int i, int x, IntBinaryOperator f) { int o = array[i]; array[i] = f.applyAsInt(o, x); return o; }
    public final int accumulateAndGet(int i, int x, IntBinaryOperator f) { return array[i] = f.applyAsInt(array[i], x); }
    public final int getAndIncrement(int i) { return array[i]++; }
    public final int getAndDecrement(int i) { return array[i]--; }
    public final int getAndAdd(int i, int d) { int o = array[i]; array[i] += d; return o; }
    public final int incrementAndGet(int i) { return ++array[i]; }
    public final int decrementAndGet(int i) { return --array[i]; }
    public final int addAndGet(int i, int d) { return array[i] += d; }

    public String toString() { return java.util.Arrays.toString(array); }
}
