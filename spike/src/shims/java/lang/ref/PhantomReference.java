package java.lang.ref;

/**
 * Web shim: no GC hooks, get() is always null. Extends WeakReference (non-sealed) because
 * TeaVM's Reference has no (referent, queue) constructor to call.
 */
public class PhantomReference<T> extends WeakReference<T> {
    public PhantomReference(T referent, ReferenceQueue<? super T> q) { super(referent, q); }
    public T get() { return null; }
}
