package java.lang;

/** Web shim: TeaVM's Thread has no State enum. Declared under its binary name, like Spliterators$AbstractSpliterator. */
public enum Thread$State {
    NEW, RUNNABLE, BLOCKED, WAITING, TIMED_WAITING, TERMINATED
}
