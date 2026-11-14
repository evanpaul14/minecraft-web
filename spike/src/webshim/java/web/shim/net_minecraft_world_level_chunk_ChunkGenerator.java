package web.shim;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.WebBackgroundExecutor;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * The two heavy world generation steps (biome and noise fills, seconds per chunk here) submit their work with
 * {@code CompletableFuture.supplyAsync} to the worldgen fiber's heavy queue (net_minecraft_TracingExecutor.override_forName).
 * The chunk is tagged while the call submits, so the queue can run the fill nearest the player first instead of the oldest
 * (after walking, the fills of chunks behind the player held up the ones ahead; see WebBackgroundExecutor).
 */
public final class net_minecraft_world_level_chunk_ChunkGenerator {
    private net_minecraft_world_level_chunk_ChunkGenerator() {}

    public static CompletableFuture<ChunkAccess> override_createBiomes(ChunkGenerator self, RandomState randomState, Blender blender,
            StructureManager structureManager, ChunkAccess chunk) {
        ChunkPos pos = chunk.getPos();
        WebBackgroundExecutor.tagHeavy(pos.x(), pos.z());
        try {
            return self.createBiomes(randomState, blender, structureManager, chunk);
        } finally {
            WebBackgroundExecutor.untagHeavy();
        }
    }

    public static CompletableFuture<ChunkAccess> override_buildTerrain(ChunkGenerator self, ChunkAccess chunk, Blender blender,
            RandomState randomState, StructureManager structureManager, BiomeManager biomeManager, WorldGenRegion region,
            Set<Holder<Biome>> biomes) {
        ChunkPos pos = chunk.getPos();
        WebBackgroundExecutor.tagHeavy(pos.x(), pos.z());
        try {
            return self.buildTerrain(chunk, blender, randomState, structureManager, biomeManager, region, biomes);
        } finally {
            WebBackgroundExecutor.untagHeavy();
        }
    }
}
