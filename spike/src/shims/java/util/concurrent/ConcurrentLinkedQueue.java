package java.util.concurrent;

import java.util.ArrayDeque;
import java.util.Collection;

/** Web shim: single thread, so a plain ArrayDeque (null elements rejected, like the original). */
public class ConcurrentLinkedQueue<E> extends java.util.WebArrayDeque<E> {
    public ConcurrentLinkedQueue() {}
    public ConcurrentLinkedQueue(Collection<? extends E> c) { super(c); }
}
