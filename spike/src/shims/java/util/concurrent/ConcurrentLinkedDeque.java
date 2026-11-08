package java.util.concurrent;

import java.util.ArrayDeque;
import java.util.Collection;

public class ConcurrentLinkedDeque<E> extends java.util.WebArrayDeque<E> {
    public ConcurrentLinkedDeque() {}
    public ConcurrentLinkedDeque(Collection<? extends E> c) { super(c); }
}
