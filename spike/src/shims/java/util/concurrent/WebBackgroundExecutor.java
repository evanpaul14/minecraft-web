package java.util.concurrent;

import java.util.ArrayList;
import java.util.List;

/**
 * Web shim helper: a real background "thread" (a TeaVM fiber) for work the game runs off-thread and does not need right away.
 * Executors are inline everywhere else (see InlineExecutorService), which turned the stronghold ring search
 * ({@code ChunkGeneratorStructureState.generateRingPositions}, ~100 s in the worker) into a blocking step of world creation.
 *
 * <p>Fibers are cooperative and a task cannot be interrupted, so each task blocks the other fibers while it runs. To keep the
 * server responsive the queue is paced: after a task of d ms the fiber sleeps {@link #PACE} * d ms, i.e. it takes about
 * 1 / (PACE + 1) of the CPU. Work is held until {@link #release()} (the server calls it once a player is in the world), except
 * while some thread waits on a result (CompletableFuture.join), when tasks run back to back.
 */
public final class WebBackgroundExecutor implements Executor {
    private static final int PACE = 4;
    private static final WebBackgroundExecutor INSTANCE = new WebBackgroundExecutor();

    private static final List<Runnable> queue = new ArrayList<>();
    private static int head;
    private static boolean running;
    private static boolean started;
    private static int done;
    private static volatile boolean released;
    static volatile int waiters;

    private WebBackgroundExecutor() {}

    public static Executor instance() { return INSTANCE; }

    /** Lets queued work start (it waits for this unless someone blocks on it). */
    public static void release() { released = true; }

    /** True while tasks are queued or running, so a blocking wait can still be satisfied. */
    static boolean busy() { return running || head < queue.size(); }

    @Override
    public void execute(Runnable command) {
        if (command == null) throw new NullPointerException();
        queue.add(command);
        if (!started) {
            started = true;
            Thread t = new Thread(WebBackgroundExecutor::loop, "web-background");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void loop() {
        while (true) {
            try {
                if (head >= queue.size() || (!released && waiters == 0)) {
                    if (head > 0 && head >= queue.size()) { queue.clear(); head = 0; }
                    Thread.sleep(20);
                    continue;
                }
                Runnable task = queue.get(head);
                queue.set(head++, null);
                long t0 = System.currentTimeMillis();
                running = true;
                try {
                    task.run();
                } catch (Throwable t) {
                    System.err.println("Uncaught exception in background task: " + t);
                } finally {
                    running = false;
                }
                long d = System.currentTimeMillis() - t0;
                done++;
                if (done % 16 == 0 || head >= queue.size())
                    System.out.println("[bg] " + done + " tasks done, " + (queue.size() - head) + " queued, last " + d + " ms, waiters " + waiters);
                Thread.sleep(waiters > 0 ? 1 : Math.max(1, PACE * d));
            } catch (InterruptedException e) {
                // cooperative runtime: nothing interrupts this fiber
            }
        }
    }
}
