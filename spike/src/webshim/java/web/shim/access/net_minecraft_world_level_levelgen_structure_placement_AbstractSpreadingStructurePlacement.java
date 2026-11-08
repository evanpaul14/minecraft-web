package web.shim.access;

import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.AbstractSpreadingStructurePlacement;

/** Bridge to the protected {@code isPlacementChunk} (see RedirectTransformer.rewriteAccessCalls). Never executed. */
public final class net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement {
    private net_minecraft_world_level_levelgen_structure_placement_AbstractSpreadingStructurePlacement() {}

    public static native boolean isPlacementChunk(AbstractSpreadingStructurePlacement self, ChunkGeneratorStructureState state,
                                                  int chunkX, int chunkZ);
}
