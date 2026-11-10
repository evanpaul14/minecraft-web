package web.shim;

import net.minecraft.client.multiplayer.resolver.ServerRedirectHandler;

/**
 * SRV lookups go through JNDI's DNS provider (com.sun.jndi.dns), which does not exist in the browser: the lookup would only log
 * a ClassNotFoundException. Server addresses are used as typed (host[:port], default 25565); the relay resolves the host name.
 */
public final class net_minecraft_client_multiplayer_resolver_ServerRedirectHandler {
    private net_minecraft_client_multiplayer_resolver_ServerRedirectHandler() {}

    public static ServerRedirectHandler override_createDnsSrvRedirectHandler() {
        return ServerRedirectHandler.EMPTY;
    }
}
