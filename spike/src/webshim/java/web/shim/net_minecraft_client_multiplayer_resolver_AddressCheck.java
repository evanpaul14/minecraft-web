package web.shim;

import com.mojang.patchy.MojangBlockListSupplier;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.resolver.AddressCheck;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/**
 * Mojang's server block list. Vanilla finds the supplier with ServiceLoader (com.mojang.patchy) and fetches
 * sessionserver.mojang.com/blockedservers while ServerNameResolver's static initializer runs; neither works here (no service
 * files; a web request suspends, which a sync class initializer may not). The same supplier is used directly instead, and the
 * list is fetched (through the dev server's HTTP relay) on the first check, on the connecting thread, then kept for the
 * session. If it cannot be fetched every address is allowed, as in vanilla.
 */
public final class net_minecraft_client_multiplayer_resolver_AddressCheck {
    private net_minecraft_client_multiplayer_resolver_AddressCheck() {}

    private static Predicate<String> blockList;
    private static boolean fetched;

    private static Predicate<String> blockList() {
        if (!fetched) {
            fetched = true;
            long t0 = System.currentTimeMillis();
            Predicate<String> list = null;
            try {
                list = new MojangBlockListSupplier().createBlockList();
            } catch (RuntimeException e) {
                System.out.println("[blocklist] fetch failed: " + e);
            }
            blockList = list;
            System.out.println("[blocklist] " + (list != null ? "Mojang server block list loaded" : "unavailable, every address allowed")
                + " (" + (System.currentTimeMillis() - t0) + " ms)");
        }
        return blockList;
    }

    public static AddressCheck override_createFromService() {
        return new AddressCheck() {
            @Override public boolean isAllowed(ResolvedServerAddress address) {
                Predicate<String> list = blockList();
                return list == null || !(list.test(address.getHostName()) || list.test(address.getHostIp()));
            }

            @Override public boolean isAllowed(ServerAddress address) {
                Predicate<String> list = blockList();
                return list == null || !list.test(address.getHost());
            }
        };
    }
}
