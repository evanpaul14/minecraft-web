package web.shim;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.authlib.services.request.JoinMinecraftServerRequest;
import com.mojang.authlib.services.response.ErrorResponse;
import com.mojang.authlib.services.response.HasJoinedMinecraftServerResponse;
import com.mojang.authlib.services.response.MinecraftProfilePropertiesResponse;
import com.mojang.authlib.services.response.MinecraftTexturesPayload;
import com.mojang.authlib.services.response.NameAndId;
import com.mojang.authlib.services.response.discovery.Discovery;
import com.mojang.authlib.services.response.discovery.DiscoveryResponse;
import com.mojang.authlib.services.response.discovery.Endpoint;
import com.mojang.authlib.services.response.discovery.Endpoints;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Gson adapters for authlib's JSON records. Gson builds records (and classes without a no-arg constructor) through
 * reflection or sun.misc.Unsafe, neither of which TeaVM has ("Unable to create instance of class ... DiscoveryResponse"),
 * so every authlib response failed to parse and every service looked unavailable. This factory, added to every Gson by
 * {@link com_google_gson_GsonBuilder#override_create}, reads and writes the types on the paths the web client uses: service
 * discovery, the services' public keys, profile lookups by name and id, texture payloads, the session join and errors.
 * Other types are left to Gson. Unknown JSON fields are ignored, missing ones become null, as with Gson's reflection.
 */
final class AuthlibJson implements TypeAdapterFactory {
    static final AuthlibJson INSTANCE = new AuthlibJson();

    private static final Map<String, BiFunction<Gson, JsonElement, Object>> READERS = new HashMap<>();
    private static final Map<String, BiFunction<Gson, Object, JsonElement>> WRITERS = new HashMap<>();

    private static void reader(String className, BiFunction<Gson, JsonElement, Object> f) { READERS.put(className, f); }

    static {
        reader(DiscoveryResponse.class.getName(), (g, e) -> {
            JsonObject o = e.getAsJsonObject();
            return new DiscoveryResponse(str(o, "environment"), str(o, "product"), o.has("discovery") ? discovery(o.getAsJsonObject("discovery")) : null);
        });
        reader(Discovery.class.getName(), (g, e) -> discovery(e.getAsJsonObject()));
        reader(Endpoints.class.getName(), (g, e) -> endpoints(e));
        reader(Endpoint.class.getName(), (g, e) -> endpoint(e));
        reader(NameAndId.class.getName(), (g, e) -> {
            JsonObject o = e.getAsJsonObject();
            return new NameAndId(uuid(o, "id"), str(o, "name"));
        });
        reader(MinecraftProfilePropertiesResponse.class.getName(), (g, e) -> {
            JsonObject o = e.getAsJsonObject();
            return new MinecraftProfilePropertiesResponse(uuid(o, "id"), str(o, "name"), properties(g, o), Set.of());
        });
        reader(HasJoinedMinecraftServerResponse.class.getName(), (g, e) -> {
            JsonObject o = e.getAsJsonObject();
            return new HasJoinedMinecraftServerResponse(uuid(o, "id"), properties(g, o), Set.of());
        });
        reader(MinecraftTexturesPayload.class.getName(), (g, e) -> {
            JsonObject o = e.getAsJsonObject();
            Map<MinecraftProfileTexture.Type, MinecraftProfileTexture> textures = new EnumMap<>(MinecraftProfileTexture.Type.class);
            if (o.has("textures") && o.get("textures").isJsonObject()) {
                for (Map.Entry<String, JsonElement> t : o.getAsJsonObject("textures").entrySet()) {
                    MinecraftProfileTexture.Type type;
                    try { type = MinecraftProfileTexture.Type.valueOf(t.getKey()); } catch (IllegalArgumentException ex) { continue; }
                    textures.put(type, texture(t.getValue()));
                }
            }
            return new MinecraftTexturesPayload(o.has("timestamp") ? o.get("timestamp").getAsLong() : 0L, uuid(o, "profileId"),
                str(o, "profileName"), o.has("isPublic") && o.get("isPublic").getAsBoolean(), textures);
        });
        reader(MinecraftProfileTexture.class.getName(), (g, e) -> texture(e));
        reader(ErrorResponse.class.getName(), (g, e) -> {
            if (!e.isJsonObject()) return new ErrorResponse(null, null, e.toString(), Map.of());
            JsonObject o = e.getAsJsonObject();
            Map<String, Object> details = new LinkedHashMap<>();
            if (o.has("details") && o.get("details").isJsonObject())
                for (Map.Entry<String, JsonElement> d : o.getAsJsonObject("details").entrySet()) details.put(d.getKey(), d.getValue().toString());
            return new ErrorResponse(str(o, "path"), str(o, "error"), str(o, "errorMessage"), details);
        });
        // Package-private records of MinecraftServicesKeyInfo: built through access bridges.
        reader("com.mojang.authlib.services.MinecraftServicesKeyInfo$KeyData", (g, e) -> keyData(g, e));
        reader("com.mojang.authlib.services.MinecraftServicesKeyInfo$KeySetResponse", (g, e) -> {
            JsonObject o = e.getAsJsonObject();
            return web.shim.access.com_mojang_authlib_services_MinecraftServicesKeyInfo$KeySetResponse._new(
                keyList(g, o, "profilePropertyKeys"), keyList(g, o, "playerCertificateKeys"));
        });

        WRITERS.put(JoinMinecraftServerRequest.class.getName(), (g, v) -> {
            JoinMinecraftServerRequest r = (JoinMinecraftServerRequest) v;
            JsonObject o = new JsonObject();
            o.addProperty("accessToken", r.accessToken());
            o.addProperty("selectedProfile", r.selectedProfile() == null ? null : r.selectedProfile().toString().replace("-", ""));
            o.addProperty("serverId", r.serverId());
            return o;
        });
    }

    private AuthlibJson() {}

    @Override
    @SuppressWarnings("unchecked")
    public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
        String name = type.getRawType().getName();
        BiFunction<Gson, JsonElement, Object> read = READERS.get(name);
        BiFunction<Gson, Object, JsonElement> write = WRITERS.get(name);
        if (read == null && write == null) return null;
        TypeAdapter<JsonElement> tree = gson.getAdapter(JsonElement.class);
        return new TypeAdapter<T>() {
            @Override public void write(JsonWriter out, T value) throws IOException {
                if (value == null) { out.nullValue(); return; }
                if (write == null) throw new IOException("mcweb: no JSON writer for " + name);
                tree.write(out, write.apply(gson, value));
            }

            @Override public T read(JsonReader in) throws IOException {
                JsonElement e = tree.read(in);
                if (e == null || e.isJsonNull()) return null;
                if (read == null) throw new IOException("mcweb: no JSON reader for " + name);
                return (T) read.apply(gson, e);
            }
        };
    }

    // --- helpers ----------------------------------------------------------------------------------------------------------

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static UUID uuid(JsonObject o, String k) {
        String s = str(o, k);
        if (s == null) return null;
        if (s.length() == 32) s = s.substring(0, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16) + "-" + s.substring(16, 20) + "-" + s.substring(20);
        return UUID.fromString(s);
    }

    private static PropertyMap properties(Gson g, JsonObject o) {
        JsonElement p = o.get("properties");
        return p == null || p.isJsonNull() ? new PropertyMap(com.google.common.collect.ImmutableMultimap.of()) : g.fromJson(p, PropertyMap.class);
    }

    private static Discovery discovery(JsonObject o) {
        return new Discovery(str(o, "product"), endpoints(o.get("authentication")), endpoints(o.get("session")), endpoints(o.get("player")),
            endpoints(o.get("profiles")), endpoints(o.get("telemetry")));
    }

    private static Endpoints endpoints(JsonElement e) {
        if (e == null || !e.isJsonObject()) return Endpoints.empty();
        JsonElement eps = e.getAsJsonObject().get("endpoints");
        Map<String, Endpoint> map = new LinkedHashMap<>();
        if (eps != null && eps.isJsonObject())
            for (Map.Entry<String, JsonElement> x : eps.getAsJsonObject().entrySet()) map.put(x.getKey(), endpoint(x.getValue()));
        return new Endpoints(map);
    }

    private static Endpoint endpoint(JsonElement e) {
        JsonObject o = e.getAsJsonObject();
        List<String> valid = null;
        if (o.has("validUris") && o.get("validUris").isJsonArray()) {
            valid = new ArrayList<>();
            for (JsonElement u : o.getAsJsonArray("validUris")) valid.add(u.getAsString());
        }
        return valid == null ? new Endpoint(str(o, "uri")) : new Endpoint(str(o, "uri"), valid);
    }

    private static MinecraftProfileTexture texture(JsonElement e) {
        JsonObject o = e.getAsJsonObject();
        Map<String, String> meta = null;
        if (o.has("metadata") && o.get("metadata").isJsonObject()) {
            meta = new HashMap<>();
            for (Map.Entry<String, JsonElement> m : o.getAsJsonObject("metadata").entrySet()) meta.put(m.getKey(), m.getValue().getAsString());
        }
        return new MinecraftProfileTexture(str(o, "url"), meta);
    }

    private static Object keyData(Gson g, JsonElement e) {
        JsonElement k = e.getAsJsonObject().get("publicKey");
        ByteBuffer b = k == null || k.isJsonNull() ? null : g.fromJson(k, ByteBuffer.class);
        return web.shim.access.com_mojang_authlib_services_MinecraftServicesKeyInfo$KeyData._new(b);
    }

    private static List<Object> keyList(Gson g, JsonObject o, String k) {
        List<Object> out = new ArrayList<>();
        JsonElement a = o.get(k);
        if (a instanceof JsonArray arr) for (JsonElement x : arr) out.add(keyData(g, x));
        return out;
    }
}
