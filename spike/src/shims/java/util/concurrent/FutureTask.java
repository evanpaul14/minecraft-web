package java.util.concurrent;

/** Web shim: single-thread FutureTask. get() on an unfinished task cannot block. */
public class FutureTask<V> implements RunnableFuture<V> {
    private Callable<V> callable;
    private boolean done;
    private boolean cancelled;
    private V result;
    private Throwable failure;

    public FutureTask(Callable<V> callable) {
        if (callable == null) throw new NullPointerException();
        this.callable = callable;
    }

    public FutureTask(Runnable runnable, V result) {
        this(Executors.callable(runnable, result));
    }

    public boolean isCancelled() { return cancelled; }
    public boolean isDone() { return done; }

    public boolean cancel(boolean mayInterruptIfRunning) {
        if (done) return false;
        done = true;
        cancelled = true;
        done();
        return true;
    }

    public V get() throws InterruptedException, ExecutionException {
        if (!done) throw new IllegalStateException("FutureTask.get() would block forever on a single-thread runtime");
        return report();
    }

    public V get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
        if (!done) throw new TimeoutException();
        return report();
    }

    private V report() throws ExecutionException {
        if (cancelled) throw new CancellationException();
        if (failure != null) throw new ExecutionException(failure);
        return result;
    }

    protected void done() {}

    protected void set(V v) {
        if (done) return;
        result = v;
        done = true;
        done();
    }

    protected void setException(Throwable t) {
        if (done) return;
        failure = t;
        done = true;
        done();
    }

    public void run() {
        if (done) return;
        try {
            set(callable.call());
        } catch (Throwable t) {
            setException(t);
        }
    }

    protected boolean runAndReset() {
        if (done) return false;
        try {
            callable.call();
            return true;
        } catch (Throwable t) {
            setException(t);
            return false;
        }
    }
}
