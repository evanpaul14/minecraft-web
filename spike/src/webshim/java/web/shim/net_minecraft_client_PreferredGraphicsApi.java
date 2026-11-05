package web.shim;

import com.mojang.renderpearl.api.device.GpuBackend;
import net.minecraft.client.PreferredGraphicsApi;

/** The browser has one backend, whatever the option says. */
public final class net_minecraft_client_PreferredGraphicsApi {
    private net_minecraft_client_PreferredGraphicsApi() {}

    public static GpuBackend[] override_getBackendsToTry(PreferredGraphicsApi self) {
        return new GpuBackend[] { WebGpuBackend.INSTANCE };
    }
}
