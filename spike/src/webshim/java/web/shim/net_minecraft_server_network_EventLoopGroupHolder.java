package web.shim;

import net.minecraft.server.network.EventLoopGroupHolder;

/**
 * There are no Netty socket transports (KQueue/Epoll/NIO probes throw); remote connections are {@link SocketConnection}s that
 * never use the event loop group, so callers get the local holder.
 */
public final class net_minecraft_server_network_EventLoopGroupHolder {
    private net_minecraft_server_network_EventLoopGroupHolder() {}

    public static EventLoopGroupHolder override_remote(boolean useNativeTransport) {
        return EventLoopGroupHolder.local();
    }
}
