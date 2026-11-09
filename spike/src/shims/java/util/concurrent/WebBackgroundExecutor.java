package java.util.concurrent;

import java.util.ArrayList;
import java.util.List;

/**
 * Web shim helper: a real background "thread" (a TeaVM fiber) for work the game runs off-thread on the JVM. Executors are
 * inline everywhere else (see InlineExecutorService), which turned that work into blocking steps of the calling thread.
 * Two instances:
 * <ul>
 *   <li>{@link #instance()}: the stronghold ring search ({@code ChunkGeneratorStructureState.generateRingPositions}, ~100 s in
 *   the worker). Held until {@link #release()} (the server calls it once a player is in the world), and after that it only
 *   runs while the worldgen fiber is idle: terrain near the player comes first. Chunks near spawn never need the rings
 *   (AbstractSpreadingStructurePlacement shim); a far chunk that does waits on them, and waiters lift every hold.</li>
 *   <li>{@link #worldgen()}: ChunkMap's executor (chunk generation steps, lighting, ticket updates), so the server thread keeps
 *   ticking and sending chunks while the world generates. Never held. Unpaced before {@link #release()} (spawn preparation:
 *   the server only waits for it).</li>
 * </ul>
 *
 * <p>Fibers are cooperative and a task cannot be interrupted, so each task blocks the other fibers while it runs. After
 * {@link #release()}, once a slice of work has run, a fiber yields to the server while its next tick is due (see
 * {@link #setServerDue}), for at most pace * (slice busy time): it takes at least 1 / (pace + 1) of the CPU when the server
 * is overloaded, and all spare CPU when it is not. (A fixed sleep of pace * d left the CPU half idle with 2 ms server ticks;
 * no yield at all ran one heavy fill (~2.5 s) between every two ticks: 3-4 TPS, run g5.) While some thread waits on a
 * result (CompletableFuture.join), tasks run back to back.
 */
public final class WebBackgroundExecutor implements Executor {
    private static final WebBackgroundExecutor STRUCTURES = new WebBackgroundExecutor("web-background", 4, 4, 4000, true);
    private static final WebBackgroundExecutor WORLDGEN = new WebBackgroundExecutor("web-worldgen", 0, 1, 1000, false);
    private static final WebBackgroundExecutor[] ALL = { STRUCTURES, WORLDGEN };

    private static final long SLICE_MILLIS = 25;
    private static volatile boolean released;
    /** True while the server's next tick is due (set by the server worker); null outside it. */
    private static volatile java.util.function.BooleanSupplier serverDue;
    static volatile int waiters;

    private final String name;
    private final int paceBeforeRelease;
    private final int paceAfterRelease;
    private final long maxPaceSleepMillis;
    private final boolean heldUntilRelease;
    private final TaskQueue queue = new TaskQueue();
    /** Second-priority queue (heavy chunk fills); runs only while {@link #queue} is empty. */
    private final TaskQueue heavy = new TaskQueue();
    private final Executor heavyExecutor = command -> submit(heavy, command);
    private boolean running;
    private Thread thread;
    private int done;
    private long busyMillis;

    private WebBackgroundExecutor(String name, int paceBeforeRelease, int paceAfterRelease, long maxPaceSleepMillis, boolean heldUntilRelease) {
        this.maxPaceSleepMillis = maxPaceSleepMillis;
        this.name = name;
        this.paceBeforeRelease = paceBeforeRelease;
        this.paceAfterRelease = paceAfterRelease;
        this.heldUntilRelease = heldUntilRelease;
    }

    /** The stronghold ring search executor. */
    public static Executor instance() { return STRUCTURES; }

    /** ChunkMap's executor (world generation, lighting, chunk ticket updates). */
    public static Executor worldgen() { return WORLDGEN; }

    /**
     * The heavy steps of world generation (biome and noise fills, ~2.5 s per chunk), on the worldgen fiber but behind its
     * main queue: a generation task whose fill just finished resumes before fills of farther chunks start, so the chunks
     * nearest the player complete first instead of every queued chunk advancing one step at a time.
     */
    public static Executor worldgenHeavy() { return WORLDGEN.heavyExecutor; }

    /** Lets held work start and switches to the in-world pacing (the server calls it once a player is in the world). */
    public static void release() { released = true; }

    /** The server worker registers a check for "the next server tick is due", so background fibers can yield to it. */
    public static void setServerDue(java.util.function.BooleanSupplier due) { serverDue = due; }

    private boolean hasWork() { return running || !queue.isEmpty() || !heavy.isEmpty(); }

    /**
     * True while some executor other than the current thread's own has tasks queued or running, so a blocking wait on this
     * thread can still be satisfied (a fiber that waits for its own queue would wait forever).
     */
    static boolean busy() {
        Thread current = Thread.currentThread();
        for (WebBackgroundExecutor e : ALL) {
            if (e.thread == current) continue;
            if (e.running || !e.queue.isEmpty() || !e.heavy.isEmpty()) return true;
        }
        return false;
    }

    @Override
    public void execute(Runnable command) { submit(queue, command); }

    private void submit(TaskQueue q, Runnable command) {
        if (command == null) throw new NullPointerException();
        q.add(command);
        if (thread == null) {
            thread = new Thread(this::loop, name);
            thread.setDaemon(true);
            thread.start();
        }
    }

    private void loop() {
        long lastReport = System.currentTimeMillis();
        long sliceStart = lastReport;
        long sliceBusy = 0;
        while (true) {
            try {
                boolean held = heldUntilRelease && waiters == 0 && (!released || WORLDGEN.hasWork());
                if ((queue.isEmpty() && heavy.isEmpty()) || held) {
                    Thread.sleep(heldUntilRelease ? 20 : 2);
                    sliceStart = System.currentTimeMillis();
                    sliceBusy = 0;
                    continue;
                }
                Runnable task = queue.isEmpty() ? heavy.poll() : queue.poll();
                long t0 = System.currentTimeMillis();
                running = true;
                try {
                    task.run();
                } catch (Throwable t) {
                    System.err.println("Uncaught exception in background task (" + name + "): " + t);
                } finally {
                    running = false;
                }
                long now = System.currentTimeMillis();
                long d = now - t0;
                done++;
                busyMillis += d;
                if (now - lastReport >= 10_000 || (heldUntilRelease && queue.isEmpty())) {
                    System.out.println("[bg] " + name + ": " + done + " tasks done (" + busyMillis + " ms), " + queue.size()
                        + " + " + heavy.size() + " queued, last " + d + " ms, waiters " + waiters);
                    lastReport = now;
                }
                // Yield once a slice of work has run (many tasks are tiny: ticket updates, light batches).
                // d is wall time: a task that yields inside (inline executors, park) also counts the other fibers' time, so
                // the pacing sleep is capped.
                if (d >= 5000) System.out.println("[bg] " + name + ": slow task " + d + " ms: " + task.getClass().getName());
                sliceBusy += d;
                if (now - sliceStart >= SLICE_MILLIS) {
                    int pace = waiters > 0 ? 0 : released ? paceAfterRelease : paceBeforeRelease;
                    long budget = Math.min(maxPaceSleepMillis, pace * sliceBusy);
                    java.util.function.BooleanSupplier due = serverDue;
                    if (!released || due == null) {
                        Thread.sleep(Math.max(1, budget));
                    } else {
                        // Yield while the server has a tick due (it catches up back to back), up to the budget.
                        long until = System.currentTimeMillis() + budget;
                        do Thread.sleep(1); while (due.getAsBoolean() && System.currentTimeMillis() < until);
                    }
                    sliceStart = System.currentTimeMillis();
                    sliceBusy = 0;
                }
            } catch (InterruptedException e) {
                // cooperative runtime: nothing interrupts this fiber
            }
        }
    }

    /** FIFO of tasks (an ArrayList with a moving head; ArrayDeque is unreliable under TeaVM). */
    private static final class TaskQueue {
        private final List<Runnable> items = new ArrayList<>();
        private int head;

        void add(Runnable r) { items.add(r); }
        boolean isEmpty() { return head >= items.size(); }
        int size() { return items.size() - head; }

        Runnable poll() {
            Runnable r = items.get(head);
            items.set(head++, null);
            if (head >= items.size()) { items.clear(); head = 0; }
            return r;
        }
    }
}
