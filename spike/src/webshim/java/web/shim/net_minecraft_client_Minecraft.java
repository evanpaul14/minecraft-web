package web.shim;

import com.mojang.authlib.minecraft.UserApiService;
import net.minecraft.client.Minecraft;

/**
 * User properties come from a Mojang service call run on an executor and joined on the main thread. Neither the HTTP
 * client nor a blocking join exist yet, so the web build runs with the offline defaults (Phase 6 revisits auth).
 */
public final class net_minecraft_client_Minecraft {
    private net_minecraft_client_Minecraft() {}

    public static UserApiService.UserProperties override_userProperties(Minecraft self) { return UserApiService.OFFLINE_PROPERTIES; }
}
