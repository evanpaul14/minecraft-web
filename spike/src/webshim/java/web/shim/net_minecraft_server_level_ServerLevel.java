package web.shim;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * PrepareSpawnTask.Ready.spawn waits (managedBlock) for the entities of every chunk within radius 3 of the spawn chunk, which
 * generates that whole 7x7 area to FULL first: ~120 s on the worker's single thread, while the client sits on the loading
 * screen. The wait is capped at the radius of the PLAYER_SPAWN ticket (see net_minecraft_server_level_ServerChunkCache); the
 * outer chunks and their entities load after the join through the player's view-distance tickets.
 */
public final class net_minecraft_server_level_ServerLevel {
    private net_minecraft_server_level_ServerLevel() {}

    public static void override_waitForEntities(ServerLevel self, ChunkPos pos, int radius) {
        self.waitForEntities(pos, Math.min(radius, net_minecraft_server_level_ServerChunkCache.PLAYER_SPAWN_RADIUS));
    }
}
