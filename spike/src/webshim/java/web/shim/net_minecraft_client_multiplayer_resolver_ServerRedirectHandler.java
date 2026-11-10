package web.shim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerRedirectHandler;

/**
 * SRV records ({@code _minecraft._tcp.<host>}): vanilla asks JNDI's DNS provider, which does not exist in the browser. The dev
 * server resolves them with this machine's resolver ({@code /mc-dns?srv=}, tools/http-proxy.cjs). As in vanilla, only addresses
 * without an explicit port (25565) are looked up; the record with the lowest priority (then highest weight) wins, and a failed
 * lookup leaves the address unchanged. Runs on the connecting thread (ConnectScreen, the server list pinger).
 */
public final class net_minecraft_client_multiplayer_resolver_ServerRedirectHandler {
    private net_minecraft_client_multiplayer_resolver_ServerRedirectHandler() {}

    public static ServerRedirectHandler override_createDnsSrvRedirectHandler() {
        return net_minecraft_client_multiplayer_resolver_ServerRedirectHandler::lookup;
    }

    private static Optional<ServerAddress> lookup(ServerAddress address) {
        if (address.getPort() != 25565) return Optional.empty();
        String host = address.getHost();
        if (host.equalsIgnoreCase("localhost") || host.indexOf(':') >= 0 || host.matches("[0-9.]+") || host.indexOf('.') < 0)
            return Optional.empty();
        String name = "_minecraft._tcp." + host;
        try {
            HttpURLConnection c = (HttpURLConnection) URI.create(origin() + "/mc-dns?srv=" + URLEncoder.encode(name, StandardCharsets.UTF_8))
                .toURL().openConnection();
            if (c.getResponseCode() != 200) return Optional.empty();
            JsonArray recs;
            try (InputStream in = c.getInputStream()) {
                recs = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
            }
            JsonObject best = null;
            for (JsonElement e : recs) {
                JsonObject r = e.getAsJsonObject();
                if (best == null || r.get("priority").getAsInt() < best.get("priority").getAsInt()
                    || (r.get("priority").getAsInt() == best.get("priority").getAsInt() && r.get("weight").getAsInt() > best.get("weight").getAsInt()))
                    best = r;
            }
            if (best == null) return Optional.empty();
            String target = best.get("name").getAsString();
            if (target.endsWith(".")) target = target.substring(0, target.length() - 1);
            ServerAddress redirect = new ServerAddress(target, best.get("port").getAsInt());
            System.out.println("[srv] " + host + " -> " + target + ":" + redirect.getPort());
            return Optional.of(redirect);
        } catch (Exception e) {
            System.out.println("[srv] lookup of " + name + " failed: " + e);
            return Optional.empty();
        }
    }

    @org.teavm.jso.JSBody(script = "return location.origin;")
    private static native String origin();
}
