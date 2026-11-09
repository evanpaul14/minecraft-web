package web.shim;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.LevelReader;

/**
 * CatSpawner (once a minute, a random spot 8-32 blocks from a player) passes its hasChunksAt check and then reads blocks through
 * SpawnPlacements.isSpawnPositionOk, whose getChunk blocked the server tick until that chunk was generated to FULL. Right
 * after the join that was the first tick: 41-112 s (runs pace1-pace6; profile pace6: the tick sat in CatSpawner for 110 s).
 * On a server level, a position whose chunk is not loaded as a full chunk is simply not a valid spawn position.
 */
public final class net_minecraft_world_entity_SpawnPlacements {
    private net_minecraft_world_entity_SpawnPlacements() {}

    public static boolean override_isSpawnPositionOk(EntityType<?> type, LevelReader level, BlockPos pos) {
        if (level instanceof ServerLevel server
            && server.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())) == null) {
            return false;
        }
        return SpawnPlacements.isSpawnPositionOk(type, level, pos);
    }
}
