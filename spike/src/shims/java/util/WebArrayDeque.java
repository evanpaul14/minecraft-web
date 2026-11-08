package java.util;

/**
 * Web shim: TeaVM's ArrayDeque iterator advances its index a second time after Iterator.remove(), which skips an element and
 * runs past the tail (returning null); Minecraft's particle groups remove dead particles while iterating. This ring buffer
 * removes by shifting the following elements down, so the iterator simply keeps its logical position.
 *
 * <p>A java.util.ArrayDeque shim would be ignored (TeaVM's class library wins for classes it has), so this is a subclass that
 * overrides every method and never uses the superclass storage. Game code gets it through a forced constructor redirect
 * (web.shim.java_util_ArrayDeque); ConcurrentLinkedQueue/Deque shims extend it.
 */
public class WebArrayDeque<E> extends ArrayDeque<E> {
    private Object[] elements;
    private int head;
    private int size;
    private int modCount;

    /** Factories typed as ArrayDeque, so the build-time plugin can load the redirect shim without loading this java.util class. */
    public static <E> ArrayDeque<E> create() { return new WebArrayDeque<>(); }
    public static <E> ArrayDeque<E> create(int numElements) { return new WebArrayDeque<>(numElements); }
    public static <E> ArrayDeque<E> create(Collection<? extends E> c) { return new WebArrayDeque<>(c); }

    public WebArrayDeque() { this(16); }

    public WebArrayDeque(int numElements) { super(); elements = new Object[Math.max(numElements, 1) + 1]; }

    public WebArrayDeque(Collection<? extends E> c) { this(c.size()); addAll(c); }

    private int physical(int logical) { return (head + logical) % elements.length; }

    @SuppressWarnings("unchecked")
    private E at(int logical) { return (E) elements[physical(logical)]; }

    private void removeAtLogical(int logical) {
        for (int i = logical; i < size - 1; i++) elements[physical(i)] = elements[physical(i + 1)];
        elements[physical(size - 1)] = null;
        size--;
        modCount++;
    }

    public void addFirst(E e) {
        if (e == null) throw new NullPointerException();
        if (size + 1 >= elements.length) grow2();
        head = (head - 1 + elements.length) % elements.length;
        elements[head] = e;
        size++;
        modCount++;
    }

    public void addLast(E e) {
        if (e == null) throw new NullPointerException();
        if (size + 1 >= elements.length) grow2();
        elements[physical(size)] = e;
        size++;
        modCount++;
    }

    private void grow2() {
        Object[] bigger = new Object[elements.length * 2];
        for (int i = 0; i < size; i++) bigger[i] = elements[physical(i)];
        elements = bigger;
        head = 0;
    }

    public boolean offerFirst(E e) { addFirst(e); return true; }
    public boolean offerLast(E e) { addLast(e); return true; }

    public E removeFirst() { E e = pollFirst(); if (e == null) throw new NoSuchElementException(); return e; }
    public E removeLast() { E e = pollLast(); if (e == null) throw new NoSuchElementException(); return e; }

    public E pollFirst() {
        if (size == 0) return null;
        E e = at(0);
        elements[head] = null;
        head = (head + 1) % elements.length;
        size--;
        modCount++;
        return e;
    }

    public E pollLast() {
        if (size == 0) return null;
        E e = at(size - 1);
        elements[physical(size - 1)] = null;
        size--;
        modCount++;
        return e;
    }

    public E getFirst() { if (size == 0) throw new NoSuchElementException(); return at(0); }
    public E getLast() { if (size == 0) throw new NoSuchElementException(); return at(size - 1); }
    public E peekFirst() { return size == 0 ? null : at(0); }
    public E peekLast() { return size == 0 ? null : at(size - 1); }

    public boolean removeFirstOccurrence(Object o) {
        if (o == null) return false;
        for (int i = 0; i < size; i++) if (o.equals(at(i))) { removeAtLogical(i); return true; }
        return false;
    }

    public boolean removeLastOccurrence(Object o) {
        if (o == null) return false;
        for (int i = size - 1; i >= 0; i--) if (o.equals(at(i))) { removeAtLogical(i); return true; }
        return false;
    }

    public boolean add(E e) { addLast(e); return true; }
    public boolean offer(E e) { return offerLast(e); }
    public E remove() { return removeFirst(); }
    public E poll() { return pollFirst(); }
    public E element() { return getFirst(); }
    public E peek() { return peekFirst(); }
    public void push(E e) { addFirst(e); }
    public E pop() { return removeFirst(); }

    public int size() { return size; }
    public boolean isEmpty() { return size == 0; }
    public boolean contains(Object o) {
        if (o == null) return false;
        for (int i = 0; i < size; i++) if (o.equals(at(i))) return true;
        return false;
    }
    public boolean remove(Object o) { return removeFirstOccurrence(o); }

    public void clear() {
        for (int i = 0; i < elements.length; i++) elements[i] = null;
        head = 0;
        size = 0;
        modCount++;
    }

    public Iterator<E> iterator() { return new Itr(false); }
    public Iterator<E> descendingIterator() { return new Itr(true); }

    public WebArrayDeque<E> clone() { return new WebArrayDeque<E>(this); }

    public boolean addAll(Collection<? extends E> c) { boolean changed = false; for (E e : c) { addLast(e); changed = true; } return changed; }
    public boolean removeIf(java.util.function.Predicate<? super E> filter) {
        boolean removed = false;
        for (Iterator<E> it = iterator(); it.hasNext(); ) if (filter.test(it.next())) { it.remove(); removed = true; }
        return removed;
    }
    public boolean removeAll(Collection<?> c) { return removeIf(c::contains); }
    public boolean retainAll(Collection<?> c) { return removeIf(e -> !c.contains(e)); }
    public void forEach(java.util.function.Consumer<? super E> action) { for (int i = 0; i < size; i++) action.accept(at(i)); }
    public Object[] toArray() { Object[] a = new Object[size]; for (int i = 0; i < size; i++) a[i] = at(i); return a; }
    @SuppressWarnings("unchecked")
    public <T> T[] toArray(T[] a) {
        if (a.length < size) a = (T[]) java.lang.reflect.Array.newInstance(a.getClass().getComponentType(), size);
        for (int i = 0; i < size; i++) a[i] = (T) at(i);
        if (a.length > size) a[size] = null;
        return a;
    }
    public String toString() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < size; i++) { if (i > 0) sb.append(", "); sb.append(at(i)); }
        return sb.append(']').toString();
    }
    public Spliterator<E> spliterator() {
        Iterator<E> it = iterator();
        int n = size;
        return new Spliterator<E>() {
            public boolean tryAdvance(java.util.function.Consumer<? super E> action) { if (!it.hasNext()) return false; action.accept(it.next()); return true; }
            public Spliterator<E> trySplit() { return null; }
            public long estimateSize() { return n; }
            public int characteristics() { return Spliterator.ORDERED | Spliterator.NONNULL | Spliterator.SIZED; }
        };
    }

    private final class Itr implements Iterator<E> {
        private final boolean descending;
        private int next;           // logical index of the element next() returns
        private int last = -1;      // logical index of the element last returned
        private int expected = modCount;

        Itr(boolean descending) { this.descending = descending; next = descending ? size - 1 : 0; }

        public boolean hasNext() { return descending ? next >= 0 : next < size; }

        public E next() {
            if (expected != modCount) throw new ConcurrentModificationException();
            if (!hasNext()) throw new NoSuchElementException();
            last = next;
            next += descending ? -1 : 1;
            return at(last);
        }

        public void remove() {
            if (last < 0) throw new IllegalStateException();
            removeAtLogical(last);
            if (!descending) next = last; // the following elements shifted down onto `last`
            last = -1;
            expected = modCount;
        }
    }
}
