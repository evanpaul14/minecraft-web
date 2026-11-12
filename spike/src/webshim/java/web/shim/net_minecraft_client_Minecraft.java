package web.shim;

import com.mojang.authlib.minecraft.UserApiService;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * User properties come from a Mojang service call run on an executor and joined on the main thread. Neither the HTTP
 * client nor a blocking join exist yet, so the web build runs with the offline defaults (Phase 6 revisits auth).
 *
 * <p>Singleplayer worlds run in the server worker, not in an integrated server on the page thread (see {@link ServerLink}).
 */
public final class net_minecraft_client_Minecraft {
    private net_minecraft_client_Minecraft() {}

    public static UserApiService.UserProperties override_userProperties(Minecraft self) { return UserApiService.OFFLINE_PROPERTIES; }

    public static void override_doWorldLoad(Minecraft self, LevelStorageSource.LevelStorageAccess access, PackRepository packRepository,
                                            WorldStem worldStem, Optional<GameRules> gameRules, boolean newWorld) {
        if (!WebNet.available()) throw new IllegalStateException("no server worker (mcwebNet) on this page");
        ServerLink.openWorld(self, access, worldStem, gameRules, newWorld);
    }

    /**
     * A world in the server worker counts as a singleplayer server, so {@code runTick} pauses the client on pause screens and
     * {@code pauseGame} opens the pausing menu. Both read {@code singleplayerServer.isPublished()} next, which is null-safe (see
     * {@link net_minecraft_client_server_IntegratedServer}); no other caller dereferences {@code singleplayerServer}. runTick calls
     * this once per frame, which is where the pause state is passed on to the worker.
     */
    public static boolean override_hasSingleplayerServer(Minecraft self) {
        if (self.getSingleplayerServer() != null) return true;
        ServerLink.pollWorkerFiles();
        ServerLink.runDeferredOpen();
        boolean worker = ServerLink.inWorkerWorld(self);
        ServerLink.syncPause(self, worker);
        ServerLink.syncDistances(self, worker);
        return worker;
    }

    /**
     * A language picked on the language screen may not have its lang file yet (fetched on demand, WebAssets.selectLanguage): the
     * reload the screen starts right after waits for it, otherwise the new language would load without its translations.
     */
    public static java.util.concurrent.CompletableFuture<Void> override_reloadResourcePacks(Minecraft self) {
        java.util.concurrent.CompletableFuture<Void> wait = WebAssets.beforeReload();
        if (wait == null) return self.reloadResourcePacks();
        return wait.thenCompose(v -> self.reloadResourcePacks());
    }
}
