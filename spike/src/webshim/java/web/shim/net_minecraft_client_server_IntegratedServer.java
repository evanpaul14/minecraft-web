package web.shim;

import net.minecraft.client.server.IntegratedServer;

/** Worker worlds report {@code hasSingleplayerServer()} with no IntegratedServer object (see net_minecraft_client_Minecraft). */
public final class net_minecraft_client_server_IntegratedServer {
    private net_minecraft_client_server_IntegratedServer() {}

    public static boolean override_isPublished(IntegratedServer self) { return self != null && self.isPublished(); }
}
