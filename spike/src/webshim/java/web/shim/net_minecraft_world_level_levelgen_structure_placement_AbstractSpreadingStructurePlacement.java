package web.shim;

import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;

/**
 * Concentric-ring placements (strongholds) are computed in the background (see net_minecraft_TracingExecutor). Asking whether
 * a chunk is a ring chunk would wait for that search, but no ring position can be close to the world origin: ring 0 has radius
 * 4d + (r - 0.5) * 2.5d >= 2.75d chunks (d = distance, rounded to a chunk), and the biome search then moves it by at most
 * 112 blocks (< 8 chunks). Chunks inside 2.75d - 10 answer "no" at once, which is exactly what the full list would say.
 */
public final class net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement {
    private net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement() {}

    public static boolean override_isPlacementChunk(AbstractSpreadingStructurePlacement self, ChunkGeneratorStructureState state,
                                                    int chunkX, int chunkZ) {
        if (self instanceof ConcentricRingsStructurePlacement rings) {
            double min = 2.75 * rings.distance() - 10;
            if (min > 0 && (double) chunkX * chunkX + (double) chunkZ * chunkZ < min * min) return false;
        }
        return web.shim.access.net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement
            .isPlacementChunk(self, state, chunkX, chunkZ);
    }
}
