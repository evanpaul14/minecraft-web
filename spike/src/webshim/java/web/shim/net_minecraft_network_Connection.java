package web.shim;

import io.netty.channel.ChannelFuture;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.server.network.MemoryServerHandshakePacketListenerImpl;
import net.minecraft.server.network.ServerConnectionListener;
import net.minecraft.util.debugchart.LocalSampleLogger;

/**
 * Connections without Netty channels: the integrated server's LocalChannel link becomes a pair of MemoryConnections, and
 * remote servers are reached through {@link SocketConnection} (TCP over the page's WebSocket relay).
 */
public final class net_minecraft_network_Connection {
    private net_minecraft_network_Connection() {}

    public static Connection override_connectToLocalServer(SocketAddress address) {
        ServerConnectionListener listener = net_minecraft_server_network_ServerConnectionListener.current;
        if (listener == null) throw new IllegalStateException("No integrated server is listening for in-memory connections");
        MemoryConnection client = new MemoryConnection(PacketFlow.CLIENTBOUND);
        MemoryConnection server = new MemoryConnection(PacketFlow.SERVERBOUND);
        MemoryConnection.link(client, server);
        server.setListenerForServerboundHandshake(new MemoryServerHandshakePacketListenerImpl(listener.getServer(), server));
        java.util.List<Connection> connections = listener.getConnections();
        synchronized (connections) { connections.add(server); }
        return client;
    }

    /**
     * Every plain {@code new Connection(flow)} (ConnectScreen's connect thread) builds a socket connection; subclasses'
     * {@code super(...)} calls are not redirected.
     */
    public static Connection override__new(PacketFlow receiving) {
        return new SocketConnection(receiving);
    }

    /** ConnectScreen: opens the socket and returns at once (sends are queued until it is open; failures arrive as a close). */
    public static ChannelFuture override_connect(InetSocketAddress address, EventLoopGroupHolder group, Connection connection) {
        if (!(connection instanceof SocketConnection)) throw new IllegalStateException("Not a socket connection: " + connection.getClass().getName());
        ((SocketConnection) connection).open(address);
        return MemFuture.DONE;
    }

    /** The server list's status pinger. */
    public static Connection override_connectToServer(InetSocketAddress address, EventLoopGroupHolder group, LocalSampleLogger bandwidthLogger) {
        SocketConnection connection = new SocketConnection(PacketFlow.CLIENTBOUND);
        connection.open(address);
        return connection;
    }
}
