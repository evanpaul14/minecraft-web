package java.lang;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/** Web shim: single thread, so bindings are a plain per-value stack. */
public final class ScopedValue<T> {
    private final List<T> stack = new ArrayList<>();

    private ScopedValue() {}

    public static <T> ScopedValue<T> newInstance() { return new ScopedValue<>(); }

    public static <T> Carrier where(ScopedValue<T> key, T value) { return new Carrier(null, key, value); }

    public static <T> void runWhere(ScopedValue<T> key, T value, Runnable op) { where(key, value).run(op); }

    public static <T, R> R callWhere(ScopedValue<T> key, T value, Callable<? extends R> op) throws Exception {
        return where(key, value).call(op);
    }

    public static <T, R> R getWhere(ScopedValue<T> key, T value, Supplier<? extends R> op) {
        return where(key, value).get(op);
    }

    public boolean isBound() { return !stack.isEmpty(); }

    public T get() {
        if (stack.isEmpty()) throw new NoSuchElementException();
        return stack.get(stack.size() - 1);
    }

    public T orElse(T other) { return stack.isEmpty() ? other : get(); }

    public <X extends Throwable> T orElseThrow(Supplier<? extends X> exceptionSupplier) throws X {
        if (stack.isEmpty()) throw exceptionSupplier.get();
        return get();
    }

    public static final class Carrier {
        private final Carrier prev;
        private final ScopedValue<Object> key;
        private final Object value;

        @SuppressWarnings("unchecked")
        <T> Carrier(Carrier prev, ScopedValue<T> key, T value) {
            this.prev = prev;
            this.key = (ScopedValue<Object>) key;
            this.value = value;
        }

        public <T> Carrier where(ScopedValue<T> k, T v) { return new Carrier(this, k, v); }

        @SuppressWarnings("unchecked")
        public <T> T get(ScopedValue<T> k) {
            for (Carrier c = this; c != null; c = c.prev) if (c.key == k) return (T) c.value;
            throw new NoSuchElementException();
        }

        private void push() { if (prev != null) prev.push(); key.stack.add(value); }
        private void pop() { key.stack.remove(key.stack.size() - 1); if (prev != null) prev.pop(); }

        public void run(Runnable op) {
            push();
            try { op.run(); } finally { pop(); }
        }

        public <R> R call(Callable<? extends R> op) throws Exception {
            push();
            try { return op.call(); } finally { pop(); }
        }

        public <R> R get(Supplier<? extends R> op) {
            push();
            try { return op.get(); } finally { pop(); }
        }
    }
}
