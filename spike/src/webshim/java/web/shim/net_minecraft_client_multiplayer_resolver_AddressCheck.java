package web.shim;

import net.minecraft.client.multiplayer.resolver.AddressCheck;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/**
 * Vanilla builds the address check from Mojang's server block list (com.mojang.patchy, fetched from the session server at
 * first use); that fetch throws here and took ServerNameResolver's static initializer down with it, so every connect and
 * server-list ping failed with a NullPointerException. Until the block list can be fetched through the relay, every address
 * is allowed.
 */
public final class net_minecraft_client_multiplayer_resolver_AddressCheck {
    private net_minecraft_client_multiplayer_resolver_AddressCheck() {}

    public static AddressCheck override_createFromService() {
        return new AddressCheck() {
            @Override public boolean isAllowed(ResolvedServerAddress address) { return true; }
            @Override public boolean isAllowed(ServerAddress address) { return true; }
        };
    }
}
