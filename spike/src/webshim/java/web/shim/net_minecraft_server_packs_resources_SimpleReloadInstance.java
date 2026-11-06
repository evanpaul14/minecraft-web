package web.shim;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;

/** Diagnostic: remember the reload so {@link ReloadDiagnostics} can report its progress. */
public final class net_minecraft_server_packs_resources_SimpleReloadInstance {
    private net_minecraft_server_packs_resources_SimpleReloadInstance() {}

    public static ReloadInstance override_of(ResourceManager rm, List<PreparableReloadListener> listeners, Executor a, Executor b,
                                             CompletableFuture<Unit> waitFor) {
        ReloadInstance ri = SimpleReloadInstance.of(rm, listeners, a, b, waitFor);
        ReloadDiagnostics.trackInstance(ri);
        return ri;
    }
}
