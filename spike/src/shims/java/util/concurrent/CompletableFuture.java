package java.util.concurrent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Web shim: single-thread CompletableFuture. Dependents run inline when their source completes.
 * "Async" variants run inline too unless an explicit executor is given (which is itself inline by default).
 * Blocking on an incomplete future throws instead of hanging.
 */
public class CompletableFuture<T> implements Future<T>, CompletionStage<T> {
    private boolean done;
    private T value;
    private Throwable error;
    private List<Runnable> deps;

    public CompletableFuture() {}

    // ---- core ----

    private boolean finish(T v, Throwable t) {
        if (done) return false;
        done = true;
        value = v;
        error = t;
        List<Runnable> d = deps;
        deps = null;
        if (d != null) for (Runnable r : d) r.run();
        return true;
    }

    private void onDone(Runnable r) {
        if (done) {
            r.run();
        } else {
            if (deps == null) deps = new ArrayList<>();
            deps.add(r);
        }
    }

    private static Throwable wrap(Throwable t) {
        return t instanceof CompletionException ? t : new CompletionException(t);
    }

    private static Throwable unwrap(Throwable t) {
        return t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
    }

    private static void exec(Executor ex, Runnable r) {
        if (ex == null) r.run(); else ex.execute(r);
        WebYield.maybe();
    }

    // ---- static factories ----

    public static <U> CompletableFuture<U> supplyAsync(Supplier<U> supplier) { return supplyAsync(supplier, null); }

    public static <U> CompletableFuture<U> supplyAsync(Supplier<U> supplier, Executor executor) {
        CompletableFuture<U> f = new CompletableFuture<>();
        exec(executor, () -> {
            try { f.complete(supplier.get()); } catch (Throwable t) { f.finish(null, wrap(t)); }
        });
        return f;
    }

    public static CompletableFuture<Void> runAsync(Runnable runnable) { return runAsync(runnable, null); }

    public static CompletableFuture<Void> runAsync(Runnable runnable, Executor executor) {
        CompletableFuture<Void> f = new CompletableFuture<>();
        exec(executor, () -> {
            try { runnable.run(); f.complete(null); } catch (Throwable t) { f.finish(null, wrap(t)); }
        });
        return f;
    }

    public static <U> CompletableFuture<U> completedFuture(U value) {
        CompletableFuture<U> f = new CompletableFuture<>();
        f.complete(value);
        return f;
    }

    public static <U> CompletableFuture<U> failedFuture(Throwable ex) {
        CompletableFuture<U> f = new CompletableFuture<>();
        f.completeExceptionally(ex);
        return f;
    }

    public static <U> CompletionStage<U> completedStage(U value) { return completedFuture(value); }
    public static <U> CompletionStage<U> failedStage(Throwable ex) { return failedFuture(ex); }

    public static CompletableFuture<Void> allOf(CompletableFuture<?>... cfs) {
        CompletableFuture<Void> all = new CompletableFuture<>();
        if (cfs.length == 0) {
            all.complete(null);
            return all;
        }
        int[] remaining = { cfs.length };
        Throwable[] first = { null };
        for (CompletableFuture<?> cf : cfs) {
            cf.onDone(() -> {
                if (cf.error != null && first[0] == null) first[0] = cf.error;
                if (--remaining[0] == 0) {
                    if (first[0] != null) all.finish(null, wrap(first[0])); else all.complete(null);
                }
            });
        }
        return all;
    }

    public static CompletableFuture<Object> anyOf(CompletableFuture<?>... cfs) {
        CompletableFuture<Object> any = new CompletableFuture<>();
        for (CompletableFuture<?> cf : cfs) {
            cf.onDone(() -> {
                if (cf.error != null) any.finish(null, wrap(cf.error)); else any.complete(cf.value);
            });
        }
        return any;
    }

    public static Executor delayedExecutor(long delay, TimeUnit unit) { return Runnable::run; }
    public static Executor delayedExecutor(long delay, TimeUnit unit, Executor executor) { return executor; }

    // ---- completion ----

    public boolean complete(T v) { return finish(v, null); }
    public boolean completeExceptionally(Throwable ex) {
        if (ex == null) throw new NullPointerException();
        return finish(null, ex);
    }

    public CompletableFuture<T> completeAsync(Supplier<? extends T> supplier) { return completeAsync(supplier, null); }
    public CompletableFuture<T> completeAsync(Supplier<? extends T> supplier, Executor executor) {
        exec(executor, () -> {
            try { complete(supplier.get()); } catch (Throwable t) { finish(null, wrap(t)); }
        });
        return this;
    }

    public CompletableFuture<T> orTimeout(long timeout, TimeUnit unit) { return this; }
    public CompletableFuture<T> completeOnTimeout(T value, long timeout, TimeUnit unit) { return this; }

    public boolean cancel(boolean mayInterruptIfRunning) {
        return finish(null, new CancellationException());
    }

    public boolean isCancelled() { return done && error instanceof CancellationException; }
    public boolean isDone() { return done; }
    public boolean isCompletedExceptionally() { return done && error != null; }

    // ---- reading ----

    /**
     * Waits for a result that WebBackgroundExecutor may still produce (non-main threads only: the main thread is the page's
     * render loop). Any other incomplete future still throws, as nothing could ever complete it while this fiber waits.
     */
    private static int backgroundWaits;

    private void awaitBackground() {
        if (done || !WebBackgroundExecutor.busy() || "main".equals(Thread.currentThread().getName())) return;
        WebBackgroundExecutor.waiters++;
        if (backgroundWaits++ % 100 == 0)
            System.out.println("[bg] " + Thread.currentThread().getName() + " waits for a background result (" + backgroundWaits + " waits)");
        try {
            while (!done && WebBackgroundExecutor.busy()) Thread.sleep(1);
        } catch (InterruptedException e) {
            // cooperative runtime: not interrupted
        } finally {
            WebBackgroundExecutor.waiters--;
        }
    }

    public T get() throws InterruptedException, ExecutionException {
        awaitBackground();
        if (!done) throw new IllegalStateException("CompletableFuture.get() would block forever on a single-thread runtime");
        if (error != null) {
            if (error instanceof CancellationException) throw (CancellationException) error;
            throw new ExecutionException(unwrap(error));
        }
        return value;
    }

    public T get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
        if (!done) throw new TimeoutException();
        return get();
    }

    public T join() {
        awaitBackground();
        if (!done) throw new IllegalStateException("CompletableFuture.join() would block forever on a single-thread runtime");
        if (error != null) {
            if (error instanceof CancellationException) throw (CancellationException) error;
            throw (RuntimeException) wrap(error);
        }
        return value;
    }

    public T getNow(T valueIfAbsent) { return done ? join() : valueIfAbsent; }

    public T resultNow() {
        if (!done || error != null) throw new IllegalStateException();
        return value;
    }

    public Throwable exceptionNow() {
        if (!done || error == null) throw new IllegalStateException();
        return unwrap(error);
    }

    public int getNumberOfDependents() { return deps == null ? 0 : deps.size(); }

    public CompletableFuture<T> toCompletableFuture() { return this; }

    public <U> CompletableFuture<U> newIncompleteFuture() { return new CompletableFuture<>(); }

    public CompletableFuture<T> copy() { return thenApply(x -> x); }

    // ---- dependents ----

    public <U> CompletableFuture<U> thenApply(Function<? super T, ? extends U> fn) { return thenApplyAsync(fn, null); }
    public <U> CompletableFuture<U> thenApplyAsync(Function<? super T, ? extends U> fn) { return thenApplyAsync(fn, null); }

    public <U> CompletableFuture<U> thenApplyAsync(Function<? super T, ? extends U> fn, Executor ex) {
        CompletableFuture<U> d = new CompletableFuture<>();
        onDone(() -> {
            if (error != null) { d.finish(null, wrap(error)); return; }
            exec(ex, () -> {
                try { d.complete(fn.apply(value)); } catch (Throwable t) { d.finish(null, wrap(t)); }
            });
        });
        return d;
    }

    public CompletableFuture<Void> thenAccept(Consumer<? super T> action) { return thenAcceptAsync(action, null); }
    public CompletableFuture<Void> thenAcceptAsync(Consumer<? super T> action) { return thenAcceptAsync(action, null); }

    public CompletableFuture<Void> thenAcceptAsync(Consumer<? super T> action, Executor ex) {
        return thenApplyAsync(v -> { action.accept(v); return null; }, ex);
    }

    public CompletableFuture<Void> thenRun(Runnable action) { return thenRunAsync(action, null); }
    public CompletableFuture<Void> thenRunAsync(Runnable action) { return thenRunAsync(action, null); }

    public CompletableFuture<Void> thenRunAsync(Runnable action, Executor ex) {
        return thenApplyAsync(v -> { action.run(); return null; }, ex);
    }

    public <U, V> CompletableFuture<V> thenCombine(CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> fn) {
        return thenCombineAsync(other, fn, null);
    }

    public <U, V> CompletableFuture<V> thenCombineAsync(CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> fn) {
        return thenCombineAsync(other, fn, null);
    }

    public <U, V> CompletableFuture<V> thenCombineAsync(CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> fn, Executor ex) {
        CompletableFuture<V> d = new CompletableFuture<>();
        CompletableFuture<? extends U> o = other.toCompletableFuture();
        onDone(() -> o.onDone(() -> {
            Throwable err = error != null ? error : o.error;
            if (err != null) { d.finish(null, wrap(err)); return; }
            exec(ex, () -> {
                try { d.complete(fn.apply(value, o.value)); } catch (Throwable t) { d.finish(null, wrap(t)); }
            });
        }));
        return d;
    }

    public <U> CompletableFuture<U> thenCompose(Function<? super T, ? extends CompletionStage<U>> fn) { return thenComposeAsync(fn, null); }
    public <U> CompletableFuture<U> thenComposeAsync(Function<? super T, ? extends CompletionStage<U>> fn) { return thenComposeAsync(fn, null); }

    public <U> CompletableFuture<U> thenComposeAsync(Function<? super T, ? extends CompletionStage<U>> fn, Executor ex) {
        CompletableFuture<U> d = new CompletableFuture<>();
        onDone(() -> {
            if (error != null) { d.finish(null, wrap(error)); return; }
            exec(ex, () -> {
                try {
                    CompletableFuture<U> inner = fn.apply(value).toCompletableFuture();
                    inner.onDone(() -> {
                        if (inner.error != null) d.finish(null, wrap(inner.error)); else d.complete(inner.value);
                    });
                } catch (Throwable t) {
                    d.finish(null, wrap(t));
                }
            });
        });
        return d;
    }

    public <U> CompletableFuture<U> handle(BiFunction<? super T, Throwable, ? extends U> fn) { return handleAsync(fn, null); }
    public <U> CompletableFuture<U> handleAsync(BiFunction<? super T, Throwable, ? extends U> fn) { return handleAsync(fn, null); }

    public <U> CompletableFuture<U> handleAsync(BiFunction<? super T, Throwable, ? extends U> fn, Executor ex) {
        CompletableFuture<U> d = new CompletableFuture<>();
        onDone(() -> exec(ex, () -> {
            try { d.complete(fn.apply(error == null ? value : null, error)); } catch (Throwable t) { d.finish(null, wrap(t)); }
        }));
        return d;
    }

    public CompletableFuture<T> whenComplete(BiConsumer<? super T, ? super Throwable> action) { return whenCompleteAsync(action, null); }
    public CompletableFuture<T> whenCompleteAsync(BiConsumer<? super T, ? super Throwable> action) { return whenCompleteAsync(action, null); }

    public CompletableFuture<T> whenCompleteAsync(BiConsumer<? super T, ? super Throwable> action, Executor ex) {
        CompletableFuture<T> d = new CompletableFuture<>();
        onDone(() -> exec(ex, () -> {
            try {
                action.accept(error == null ? value : null, error);
            } catch (Throwable t) {
                d.finish(null, wrap(error != null ? error : t));
                return;
            }
            if (error != null) d.finish(null, wrap(error)); else d.complete(value);
        }));
        return d;
    }

    public CompletableFuture<T> exceptionally(Function<Throwable, ? extends T> fn) {
        CompletableFuture<T> d = new CompletableFuture<>();
        onDone(() -> {
            if (error == null) { d.complete(value); return; }
            try { d.complete(fn.apply(error)); } catch (Throwable t) { d.finish(null, wrap(t)); }
        });
        return d;
    }

    public <U> CompletableFuture<U> applyToEither(CompletionStage<? extends T> other, Function<? super T, U> fn) {
        CompletableFuture<U> d = new CompletableFuture<>();
        CompletableFuture<? extends T> o = other.toCompletableFuture();
        Runnable first = () -> { };
        onDone(() -> {
            if (d.done) return;
            if (error != null) d.finish(null, wrap(error)); else {
                try { d.complete(fn.apply(value)); } catch (Throwable t) { d.finish(null, wrap(t)); }
            }
        });
        o.onDone(() -> {
            if (d.done) return;
            if (o.error != null) d.finish(null, wrap(o.error)); else {
                try { d.complete(fn.apply(o.value)); } catch (Throwable t) { d.finish(null, wrap(t)); }
            }
        });
        return d;
    }

    public CompletableFuture<T> exceptionallyAsync(Function<Throwable, ? extends T> fn, Executor ex) {
        CompletableFuture<T> d = new CompletableFuture<>();
        onDone(() -> {
            if (error == null) { d.complete(value); return; }
            exec(ex, () -> {
                try { d.complete(fn.apply(error)); } catch (Throwable t) { d.finish(null, wrap(t)); }
            });
        });
        return d;
    }

    public CompletableFuture<T> exceptionallyAsync(Function<Throwable, ? extends T> fn) { return exceptionallyAsync(fn, null); }

    public CompletableFuture<T> exceptionallyComposeAsync(Function<Throwable, ? extends CompletionStage<T>> fn, Executor ex) {
        CompletableFuture<T> d = new CompletableFuture<>();
        onDone(() -> {
            if (error == null) { d.complete(value); return; }
            exec(ex, () -> {
                try {
                    CompletableFuture<T> inner = fn.apply(error).toCompletableFuture();
                    inner.onDone(() -> {
                        if (inner.error != null) d.finish(null, wrap(inner.error)); else d.complete(inner.value);
                    });
                } catch (Throwable t) {
                    d.finish(null, wrap(t));
                }
            });
        });
        return d;
    }

    public CompletableFuture<T> exceptionallyCompose(Function<Throwable, ? extends CompletionStage<T>> fn) { return exceptionallyComposeAsync(fn, null); }

    public String toString() {
        return super.toString() + (done ? (error != null ? "[Completed exceptionally: " + error + "]" : "[Completed normally]") : "[Not completed]");
    }
}
