package java.util.concurrent.atomic;

import java.util.function.LongBinaryOperator;
import java.util.function.LongUnaryOperator;

/** Web shim: single thread, plain array. */
public class AtomicLongArray implements java.io.Serializable {
    private final long[] array;

    public AtomicLongArray(int length) { array = new long[length]; }
    public AtomicLongArray(long[] a) { array = a.clone(); }

    public final int length() { return array.length; }
    public final long get(int i) { return array[i]; }
    public final void set(int i, long v) { array[i] = v; }
    public final void lazySet(int i, long v) { array[i] = v; }
    public final long getPlain(int i) { return array[i]; }
    public final void setPlain(int i, long v) { array[i] = v; }
    public final long getOpaque(int i) { return array[i]; }
    public final void setOpaque(int i, long v) { array[i] = v; }
    public final long getAcquire(int i) { return array[i]; }
    public final void setRelease(int i, long v) { array[i] = v; }
    public final long getAndSet(int i, long v) { long o = array[i]; array[i] = v; return o; }
    public final boolean compareAndSet(int i, long e, long v) {
        if (array[i] == e) { array[i] = v; return true; }
        return false;
    }
    public final boolean weakCompareAndSet(int i, long e, long v) { return compareAndSet(i, e, v); }
    public final boolean weakCompareAndSetPlain(int i, long e, long v) { return compareAndSet(i, e, v); }
    public final boolean weakCompareAndSetVolatile(int i, long e, long v) { return compareAndSet(i, e, v); }
    public final long compareAndExchange(int i, long e, long v) { long o = array[i]; if (o == e) array[i] = v; return o; }
    public final long getAndUpdate(int i, LongUnaryOperator f) { long o = array[i]; array[i] = f.applyAsLong(o); return o; }
    public final long updateAndGet(int i, LongUnaryOperator f) { return array[i] = f.applyAsLong(array[i]); }
    public final long getAndAccumulate(int i, long x, LongBinaryOperator f) { long o = array[i]; array[i] = f.applyAsLong(o, x); return o; }
    public final long accumulateAndGet(int i, long x, LongBinaryOperator f) { return array[i] = f.applyAsLong(array[i], x); }
    public final long getAndIncrement(int i) { return array[i]++; }
    public final long getAndDecrement(int i) { return array[i]--; }
    public final long getAndAdd(int i, long d) { long o = array[i]; array[i] += d; return o; }
    public final long incrementAndGet(int i) { return ++array[i]; }
    public final long decrementAndGet(int i) { return --array[i]; }
    public final long addAndGet(int i, long d) { return array[i] += d; }

    public String toString() { return java.util.Arrays.toString(array); }
}
