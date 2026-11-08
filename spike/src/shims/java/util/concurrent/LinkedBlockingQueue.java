package java.util.concurrent;

import java.util.AbstractQueue;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Iterator;

/** Web shim: blocking operations that would need to wait throw instead (single-thread runtime). */
public class LinkedBlockingQueue<E> extends AbstractQueue<E> implements BlockingQueue<E> {
    private final ArrayDeque<E> items = new java.util.WebArrayDeque<>();
    private final int capacity;

    public LinkedBlockingQueue() { this(Integer.MAX_VALUE); }
    public LinkedBlockingQueue(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException();
        this.capacity = capacity;
    }
    public LinkedBlockingQueue(Collection<? extends E> c) {
        this(Integer.MAX_VALUE);
        addAll(c);
    }

    public int size() { return items.size(); }
    public Iterator<E> iterator() { return items.iterator(); }
    public int remainingCapacity() { return capacity - items.size(); }

    public boolean offer(E e) {
        if (e == null) throw new NullPointerException();
        if (items.size() >= capacity) return false;
        items.addLast(e);
        return true;
    }

    public boolean offer(E e, long timeout, TimeUnit unit) { return offer(e); }

    public void put(E e) throws InterruptedException {
        if (!offer(e)) throw new IllegalStateException("LinkedBlockingQueue.put() would block forever");
    }

    public E poll() { return items.pollFirst(); }
    public E peek() { return items.peekFirst(); }
    public E poll(long timeout, TimeUnit unit) { return items.pollFirst(); }

    public E take() throws InterruptedException {
        E e = items.pollFirst();
        if (e == null) throw new IllegalStateException("LinkedBlockingQueue.take() would block forever");
        return e;
    }

    public int drainTo(Collection<? super E> c) { return drainTo(c, Integer.MAX_VALUE); }

    public int drainTo(Collection<? super E> c, int maxElements) {
        int n = 0;
        while (n < maxElements && !items.isEmpty()) {
            c.add(items.pollFirst());
            n++;
        }
        return n;
    }
}
