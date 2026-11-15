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

    /** Custom skin imported from the page (web-host importSkin): a normalised 64x64 skin as raw RGBA bytes (no PNG decoding in the game), plus a marker file for slim arms. */
    static final String CUSTOM_SKIN = "/game/mcweb-skin.rgba", CUSTOM_SLIM = "/game/mcweb-skin.slim";
    private static int customVersion, builtVersion = -1;
    private static CompletableFuture<Optional<PlayerSkin>> customSkin;

    /** The page imported or removed a skin: the next lookup builds it again (players already in a world keep theirs until rejoin). */
    public static void customSkinChanged() { customVersion++; }

    private static CompletableFuture<Optional<PlayerSkin>> custom(GameProfile profile) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getUser() == null || profile.name() == null
            || !(profile.name().equalsIgnoreCase(mc.getUser().getName()) || profile.id().equals(mc.getUser().getProfileId()))) return null;
        if (builtVersion != customVersion) {
            builtVersion = customVersion;
            customSkin = null;
            try {
                java.nio.file.Path file = java.nio.file.Path.of(CUSTOM_SKIN);
                if (java.nio.file.Files.isRegularFile(file)) {
                    byte[] bytes = java.nio.file.Files.readAllBytes(file);
                    boolean slim = java.nio.file.Files.exists(java.nio.file.Path.of(CUSTOM_SLIM));
                    net.minecraft.resources.Identifier id = net.minecraft.resources.Identifier.fromNamespaceAndPath("mcweb",
                        "skin/v" + customVersion + "_" + Integer.toHexString(java.util.Arrays.hashCode(bytes)));
                    CompletableFuture<Optional<PlayerSkin>> done = new CompletableFuture<>();
                    customSkin = done;
                    mc.execute(() -> {
                        try {
                            if (bytes.length != 64 * 64 * 4) throw new java.io.IOException("custom skin has " + bytes.length + " bytes");
                            com.mojang.blaze3d.platform.NativeImage image = new com.mojang.blaze3d.platform.NativeImage(64, 64, false);
                            for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
                                int o = (y * 64 + x) * 4; // bytes R G B A -> ABGR int
                                image.setPixelABGR(x, y, (bytes[o + 3] & 255) << 24 | (bytes[o + 2] & 255) << 16 | (bytes[o + 1] & 255) << 8 | (bytes[o] & 255));
                            }
                            mc.getTextureManager().register(id, new net.minecraft.client.renderer.texture.DynamicTexture(() -> "mcweb custom skin", image));
                            done.complete(Optional.of(PlayerSkin.insecure(new net.minecraft.core.ClientAsset.DownloadedTexture(id, "mcweb:custom"), null, null,
                                slim ? net.minecraft.world.entity.player.PlayerModelType.SLIM : net.minecraft.world.entity.player.PlayerModelType.WIDE)));
                            System.out.println("[skin] custom skin " + id + (slim ? " (slim)" : " (wide)"));
                        } catch (Throwable t) {
                            System.out.println("[skin] custom skin unusable: " + t);
                            done.complete(Optional.empty());
                        }
                    });
                }
            } catch (Throwable t) {
                System.out.println("[skin] cannot read custom skin: " + t);
            }
        }
        return customSkin;
    }

    public static CompletableFuture<Optional<PlayerSkin>> override_get(SkinManager self, GameProfile profile) {
        CompletableFuture<Optional<PlayerSkin>> mine = custom(profile);
        if (mine != null) return mine.thenCompose(s -> s.isPresent() ? CompletableFuture.completedFuture(s) : plain(self, profile));
        return plain(self, profile);
    }

    private static CompletableFuture<Optional<PlayerSkin>> plain(SkinManager self, GameProfile profile) {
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
