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
}
