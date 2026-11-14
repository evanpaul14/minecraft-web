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
    /** Second-priority queue (heavy chunk fills); runs only while {@link #queue} is empty, nearest the player first. */
    private final NearestQueue heavy = new NearestQueue();
    private final Executor heavyExecutor = command -> {
        if (command == null) throw new NullPointerException();
        heavy.add(command, tagged, tagX, tagZ);
        start();
    };
    /** Chunk of the heavy fill being submitted (see {@link #tagHeavy}); the focus (player chunks) the heavy queue sorts by. */
    private static boolean tagged;
    private static int tagX, tagZ;
    private static volatile int[] focus = new int[0];
    private boolean running;
    private Thread thread;
    private int done;
    private long busyMillis;
    /** Heavy fills run, their time, and how many ran at each Chebyshev distance from the nearest player (last bucket: 16+). */
    private int heavyDone;
    private long heavyMillis;
    private final int[] heavyDist = new int[17];

    private String distHist() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < heavyDist.length; i++) if (heavyDist[i] > 0) sb.append(i).append(i == heavyDist.length - 1 ? "+:" : ":").append(heavyDist[i]).append(' ');
        return sb.toString().trim();
    }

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

    /**
     * Marks heavy fills submitted until {@link #untagHeavy} as belonging to chunk (x, z) (the ChunkGenerator shim wraps
     * createBiomes / buildTerrain, whose supplyAsync submits synchronously).
     */
    public static void tagHeavy(int x, int z) {
        if (!tagLogged) { tagLogged = true; System.out.println("[bg] heavy fills run nearest the player first"); }
        tagged = true; tagX = x; tagZ = z;
    }

    private static boolean tagLogged;

    public static void untagHeavy() { tagged = false; }

    /**
     * Chunks the heavy queue sorts by, as {x0, z0, x1, z1, ...} (the players' chunks; the server worker sets it every tick).
     * The fill nearest any of them (Chebyshev distance, untagged fills count as 0) runs next.
     */
    public static void setFocus(int[] chunks) { focus = chunks; }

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
        start();
    }

    private void start() {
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
                boolean isHeavy = queue.isEmpty();
                Runnable task = isHeavy ? heavy.poll(focus) : queue.poll();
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
                if (isHeavy) { heavyDone++; heavyMillis += d; heavyDist[Math.min(heavy.lastDist, heavyDist.length - 1)]++; }
                if (now - lastReport >= 10_000 || (heldUntilRelease && queue.isEmpty())) {
                    System.out.println("[bg] " + name + ": " + done + " tasks done (" + busyMillis + " ms), " + queue.size()
                        + " + " + heavy.size() + " queued, last " + d + " ms, waiters " + waiters
                        + (heavyDone > 0 ? ", heavy fills " + heavyDone + " (" + heavyMillis + " ms) by distance " + distHist() : ""));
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

    /**
     * Tasks with a chunk position; {@link #poll} takes the one nearest a focus chunk (oldest first among equals). Linear scans:
     * the queue holds at most a few hundred fills, each seconds of work.
     */
    private static final class NearestQueue {
        private Runnable[] tasks = new Runnable[64];
        private int[] xs = new int[64], zs = new int[64];
        private boolean[] has = new boolean[64];
        private int size;
        /** Distance of the last polled task from the nearest focus chunk (0 when untagged or no focus). */
        int lastDist;

        void add(Runnable r, boolean tagged, int x, int z) {
            if (size == tasks.length) {
                int n = size * 2;
                tasks = java.util.Arrays.copyOf(tasks, n);
                xs = java.util.Arrays.copyOf(xs, n);
                zs = java.util.Arrays.copyOf(zs, n);
                has = java.util.Arrays.copyOf(has, n);
            }
            tasks[size] = r; xs[size] = x; zs[size] = z; has[size] = tagged;
            size++;
        }

        boolean isEmpty() { return size == 0; }
        int size() { return size; }

        Runnable poll(int[] focus) {
            int best = 0;
            lastDist = 0;
            if (focus.length >= 2) {
                int bestD = Integer.MAX_VALUE;
                for (int i = 0; i < size; i++) {
                    int d = 0;
                    if (has[i]) {
                        d = Integer.MAX_VALUE;
                        for (int f = 0; f + 1 < focus.length; f += 2)
                            d = Math.min(d, Math.max(Math.abs(xs[i] - focus[f]), Math.abs(zs[i] - focus[f + 1])));
                    }
                    if (d < bestD) { bestD = d; best = i; if (d == 0) break; }
                }
                lastDist = bestD;
            }
            Runnable r = tasks[best];
            // Keep submission order among the rest (ties go to the oldest).
            System.arraycopy(tasks, best + 1, tasks, best, size - best - 1);
            System.arraycopy(xs, best + 1, xs, best, size - best - 1);
            System.arraycopy(zs, best + 1, zs, best, size - best - 1);
            System.arraycopy(has, best + 1, has, best, size - best - 1);
            tasks[--size] = null;
            return r;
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
