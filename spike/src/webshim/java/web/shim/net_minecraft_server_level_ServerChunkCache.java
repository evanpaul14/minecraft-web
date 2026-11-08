package web.shim;

import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/**
 * Before a player may join, PrepareSpawnTask loads a full radius-3 area (7x7 chunks plus their generation margin) around the
 * spawn point: ~160 s of world generation on the worker's single thread. The client only needs the player's own chunk to
 * spawn; the view-distance tickets then stream the rest in after the join, as on a multiplayer server. So PLAYER_SPAWN tickets
 * are capped at radius 1 (PlayerSpawnFinder's own radius-0 tickets are unchanged).
 */
public final class net_minecraft_server_level_ServerChunkCache {
    private net_minecraft_server_level_ServerChunkCache() {}

    static final int PLAYER_SPAWN_RADIUS = 1;

    public static CompletableFuture<?> override_addTicketAndLoadWithRadius(ServerChunkCache self, TicketType type, ChunkPos pos, int radius) {
        if (type == TicketType.PLAYER_SPAWN && radius > PLAYER_SPAWN_RADIUS) radius = PLAYER_SPAWN_RADIUS;
        return self.addTicketAndLoadWithRadius(type, pos, radius);
    }
}
