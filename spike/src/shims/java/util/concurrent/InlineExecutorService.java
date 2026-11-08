package java.util.concurrent;

import java.util.Collections;
import java.util.List;

/**
 * Web shim base for every pool type. Tasks run synchronously, on the caller, at submit time.
 * TODO(phase 4): replace with a real scheduler (cooperative TeaVM threads / Web Workers).
 */
class InlineExecutorService extends AbstractExecutorService {
    private boolean shutdown;

    public void execute(Runnable command) {
        if (command == null) throw new NullPointerException();
        if (shutdown) throw new RejectedExecutionException("executor shut down");
        try {
            command.run();
        } catch (Throwable t) {
            System.err.println("Uncaught exception in executor task: " + t);
        }
        WebYield.maybe();
    }

    public void shutdown() { shutdown = true; }
    public List<Runnable> shutdownNow() { shutdown = true; return Collections.emptyList(); }
    public boolean isShutdown() { return shutdown; }
    public boolean isTerminated() { return shutdown; }
    public boolean awaitTermination(long timeout, TimeUnit unit) { return shutdown; }
}
