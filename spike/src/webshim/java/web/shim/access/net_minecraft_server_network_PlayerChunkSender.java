package web.shim.access;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.network.PlayerChunkSender;

/** Bridges to private {@code PlayerChunkSender} members (see RedirectTransformer.rewriteAccessCalls / rewriteFieldAccess). Never executed. */
public final class net_minecraft_server_network_PlayerChunkSender {
    private net_minecraft_server_network_PlayerChunkSender() {}

    /** Chunks the player should receive that have not been sent yet. */
    public static native LongSet field_get_pendingChunks(PlayerChunkSender self);
}
