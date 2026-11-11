package web.shim;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.WebBackgroundExecutor;
import net.minecraft.TracingExecutor;
import org.teavm.jso.JSBody;

/**
 * The stronghold ring search ({@code ChunkGeneratorStructureState.generateRingPositions}, executor "structureRings") runs in
 * the background as on the JVM instead of inline during world creation. Chunks near spawn never need its result (see
 * net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement); anything else that does
 * waits for it (CompletableFuture.join). Chunk generation's own pools go to the worldgen fiber (see net_minecraft_server_level_ChunkMap).
 *
 * <p>Section meshing: {@code SectionRenderDispatcher.runTask} compiles one section and re-submits itself to
 * {@code Util.backgroundExecutor()}. On the JVM that hands the next section to another worker; with the inline pools here it
 * drained the whole compile queue inside one frame (100-300 ms frames while walking). One section takes 20-40 ms under
 * TeaVM, longer than a frame, so a per-frame budget of whole sections does not help either. Its runnables go to a mesher
 * fiber instead, which yields to the render loop every slice (default 4 ms) from inside a compile, between blocks
 * ({@link #meshYield()}, called through the {@code ModelBlockRenderer.tesselateBlock} redirect). The compile works on a
 * section copy and takes {@code copyLock} only around the buffer hand-off, never across a yield (the JVM runs it on worker
 * threads, so it is built for this). runTask polls the dispatcher's own queue (nearest section first), so the order is
 * vanilla's. {@code globalThis.mcwebMeshBudget} sets the slice in ms (0 = the old inline behaviour, for comparisons).
 *
 * <p>The fiber also runs the occlusion-graph rebuild (net_minecraft_client_renderer_SectionOcclusionGraph), ahead of queued
 * sections, with yield checks from {@code Node.hasSourceDirection}. Fluids yield from {@code FluidRenderer.tesselate}.
 */
public final class net_minecraft_TracingExecutor {
    private net_minecraft_TracingExecutor() {}

    private static final String DISPATCHER = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher";

    private static final ArrayDeque<Runnable> MESH = new ArrayDeque<>();
    private static double sliceMs = Double.NaN;
    private static long sliceNanos;
    private static Thread mesher;
    private static long sliceStart;
    private static int yieldCheck;
    // Stats for the [mesh] line (every ~10 s while meshing).
    private static long statRuns, statBusyNanos, statYields, statLast;
    private static int statMaxQueue;
    // Occlusion-graph rebuilds: count, wall time from start to end (incl. yields), longest.
    private static long statOccl, statOcclNanos, statOcclMax;

    @JSBody(script = "var v = globalThis.mcwebMeshBudget; return v === undefined || v === null ? -1 : +v;")
    private static native double budgetSetting();

    public static Executor override_forName(TracingExecutor self, String name) {
        if ("structureRings".equals(name)) return WebBackgroundExecutor.instance();
        // Biome and noise fills of a chunk generation step. Inline, their futures were complete at once, so
        // ChunkGenerationTask.runUntilWait never waited: one worldgen task generated a whole dependency pyramid (minutes),
        // starving server ticks. Queued, each task ends at the first async step, as on the JVM.
        if ("createBiomes".equals(name) || "buildTerrain".equals(name)) return WebBackgroundExecutor.worldgenHeavy();
        return self.forName(name);
    }

    public static void override_execute(TracingExecutor self, Runnable command) {
        if (command != null && slice() > 0 && command.getClass().getName().startsWith(DISPATCHER)) {
            MESH.add(command);
            if (MESH.size() > statMaxQueue) statMaxQueue = MESH.size();
            ensureMesher();
            return;
        }
        self.execute(command);
    }

    private static void ensureMesher() {
        if (mesher == null) {
            mesher = new Thread(net_minecraft_TracingExecutor::meshLoop, "web-mesher");
            mesher.setDaemon(true);
            mesher.start();
        }
    }

    /** True when work runs on the mesher fiber (slice > 0), false in the inline mode. */
    static boolean meshing() {
        return slice() > 0;
    }

    /** Runs {@code command} on the mesher fiber before any queued section (an occlusion-graph rebuild). */
    static void executeFirst(Runnable command) {
        MESH.addFirst(command);
        ensureMesher();
    }

    /** Wraps an occlusion-graph rebuild to record its wall time (incl. yields) for the [mesh] line. */
    static Runnable timedOcclusion(Runnable task) {
        return () -> {
            long t0 = System.nanoTime();
            try {
                task.run();
            } finally {
                long d = System.nanoTime() - t0;
                statOccl++;
                statOcclNanos += d;
                if (d > statOcclMax) statOcclMax = d;
            }
        };
    }

    private static double slice() {
        if (Double.isNaN(sliceMs)) {
            double v = budgetSetting();
            sliceMs = v < 0 ? 4 : v;
            sliceNanos = (long) (sliceMs * 1e6);
            System.out.println("[mesh] section meshing: " + (sliceMs > 0 ? "mesher fiber, " + sliceMs + " ms slices" : "inline"));
        }
        return sliceMs;
    }

    private static void meshLoop() {
        statLast = System.currentTimeMillis();
        sliceStart = System.nanoTime();
        while (true) {
            Runnable r = MESH.poll();
            if (r == null) {
                sleep(4);
                sliceStart = System.nanoTime();
                continue;
            }
            long t0 = System.nanoTime();
            try {
                r.run();
            } catch (Throwable t) {
                System.err.println("Uncaught exception in meshing task: " + t);
            }
            statRuns++;
            statBusyNanos += System.nanoTime() - t0;
            if (System.nanoTime() - sliceStart >= sliceNanos) yieldNow();
            long ms = System.currentTimeMillis();
            if (ms - statLast >= 10_000) {
                System.out.println("[mesh] " + statRuns + " runs, " + statBusyNanos / 1_000_000 + " ms wall (incl. yields), "
                    + statYields + " yields, queue " + MESH.size() + " (max " + statMaxQueue + "), occlusion rebuilds " + statOccl
                    + " (" + statOcclNanos / 1_000_000 + " ms wall, max " + statOcclMax / 1_000_000 + " ms)");
                statLast = ms;
                statRuns = statBusyNanos = statYields = 0;
                statOccl = statOcclNanos = statOcclMax = 0;
                statMaxQueue = 0;
            }
        }
    }

    /** On the mesher fiber: yields to the render loop once the current slice is used up. Elsewhere: nothing. */
    public static void meshYield() {
        if (Thread.currentThread() != mesher || (++yieldCheck & 15) != 0) return;
        if (System.nanoTime() - sliceStart >= sliceNanos) yieldNow();
    }

    private static void yieldNow() {
        statYields++;
        sleep(1);
        sliceStart = System.nanoTime();
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { /* cooperative yield only */ }
    }
}
