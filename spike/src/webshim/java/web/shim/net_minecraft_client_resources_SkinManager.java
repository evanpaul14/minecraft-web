package web.shim;

import com.mojang.authlib.GameProfile;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.SkinManager;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;

/**
 * Your own skin without signing in. With {@code ?username=Name} on the page the game plays (offline) as Name, and profiles of
 * that name that carry no textures (offline-mode servers, the integrated server) get the textures of the real account
 * called Name, looked up through Mojang's public profile API (via the dev server's relay). Every other profile goes through
 * vanilla unchanged: player heads, skulls and online profiles already carry signed textures, which vanilla downloads.
 */
public final class net_minecraft_client_resources_SkinManager {
    private net_minecraft_client_resources_SkinManager() {}

    private static CompletableFuture<Optional<GameProfile>> ownProfile;

    public static CompletableFuture<Optional<PlayerSkin>> override_get(SkinManager self, GameProfile profile) {
        String name = chosenName();
        if (name == null || profile.name() == null || !profile.name().equalsIgnoreCase(name) || profile.properties().containsKey("textures"))
            return self.get(profile);
        if (ownProfile == null) {
            ownProfile = CompletableFuture.supplyAsync(() -> {
                Optional<GameProfile> real = Minecraft.getInstance().services().profileResolver().fetchByName(name);
                System.out.println("[skin] " + name + ": " + real.map(p -> "account " + p.id() + (p.properties().containsKey("textures")
                    ? " with textures" : " without textures")).orElse("no such account, default skin"));
                return real;
            }, Util.nonCriticalIoPool());
        }
        return ownProfile.thenCompose(real -> real.isPresent() && real.get().properties().containsKey("textures")
            ? self.get(new GameProfile(profile.id(), profile.name(), real.get().properties()))
            : self.get(profile));
    }

    @org.teavm.jso.JSBody(script = "if (typeof location === 'undefined') return null; var n = new URLSearchParams(location.search).get('username');"
        + " return n && /^[A-Za-z0-9_]{3,16}$/.test(n) ? n : null;")
    private static native String chosenName();
}
