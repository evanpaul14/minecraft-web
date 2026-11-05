package java.util;

/**
 * Web shim for the nested class Spliterators.AbstractSpliterator, which TeaVM's Spliterators lacks.
 * Declared top-level under its binary name; callers reference it by that name either way.
 */
public abstract class Spliterators$AbstractSpliterator<T> implements Spliterator<T> {
    private final long est;
    private final int characteristics;

    protected Spliterators$AbstractSpliterator(long est, int additionalCharacteristics) {
        this.est = est;
        this.characteristics = (additionalCharacteristics & Spliterator.SIZED) != 0
            ? additionalCharacteristics | Spliterator.SUBSIZED : additionalCharacteristics;
    }

    public Spliterator<T> trySplit() { return null; }
    public long estimateSize() { return est; }
    public int characteristics() { return characteristics; }
}
