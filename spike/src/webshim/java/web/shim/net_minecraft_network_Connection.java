package web.shim;

import java.net.SocketAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.MemoryServerHandshakePacketListenerImpl;
import net.minecraft.server.network.ServerConnectionListener;

/** Replaces the Netty LocalChannel based client/server link of the integrated server with a pair of MemoryConnections. */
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
}
