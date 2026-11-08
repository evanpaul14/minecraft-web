package web.shim;

import java.net.SocketAddress;
import net.minecraft.server.network.ServerConnectionListener;

/** No Netty server bootstrap: remember the listener so connectToLocalServer can attach the server end of the link. */
public final class net_minecraft_server_network_ServerConnectionListener {
    private net_minecraft_server_network_ServerConnectionListener() {}

    static volatile ServerConnectionListener current;

    private static final SocketAddress ADDRESS = new SocketAddress() { @Override public String toString() { return "local:memory"; } };

    public static SocketAddress override_startMemoryChannel(ServerConnectionListener self) {
        current = self;
        return ADDRESS;
    }
}
