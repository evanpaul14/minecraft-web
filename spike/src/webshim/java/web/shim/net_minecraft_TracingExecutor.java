package web.shim;

import java.util.concurrent.Executor;
import java.util.concurrent.WebBackgroundExecutor;
import net.minecraft.TracingExecutor;

/**
 * The stronghold ring search ({@code ChunkGeneratorStructureState.generateRingPositions}, executor "structureRings") runs in
 * the background as on the JVM instead of inline during world creation. Chunks near spawn never need its result (see
 * net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement); anything else that does
 * waits for it (CompletableFuture.join).
 */
public final class net_minecraft_TracingExecutor {
    private net_minecraft_TracingExecutor() {}

    public static Executor override_forName(TracingExecutor self, String name) {
        if ("structureRings".equals(name)) return WebBackgroundExecutor.instance();
        return self.forName(name);
    }
}
