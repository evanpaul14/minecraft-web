package web.shim.access;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.util.thread.BlockableEventLoop;

/** Bridges to private {@code ServerChunkCache} members (see RedirectTransformer.rewriteAccessCalls / rewriteFieldAccess). Never executed. */
public final class net_minecraft_server_level_ServerChunkCache {
    private net_minecraft_server_level_ServerChunkCache() {}

    /** The chunk system's main-thread queue (generation results, ticket updates); the server drains it while it waits. */
    public static native BlockableEventLoop<Runnable> field_get_mainThreadProcessor(ServerChunkCache self);
}
