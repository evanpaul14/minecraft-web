package web.shim.access;

import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;

/** Bridges to private {@code Minecraft} members (see RedirectTransformer.rewriteAccessCalls / rewriteFieldAccess). Never executed. */
public final class net_minecraft_client_Minecraft {
    private net_minecraft_client_Minecraft() {}

    public static native void field_set_pendingConnection(Minecraft self, Connection connection);
    public static native void field_set_isLocalServer(Minecraft self, boolean isLocalServer);
}
