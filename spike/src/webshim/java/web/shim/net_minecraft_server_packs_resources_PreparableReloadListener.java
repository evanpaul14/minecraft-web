package web.shim;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.server.packs.resources.PreparableReloadListener;

/** Wraps each listener's reload so {@link ReloadDiagnostics} can say which ones are still running. */
public final class net_minecraft_server_packs_resources_PreparableReloadListener {
    private net_minecraft_server_packs_resources_PreparableReloadListener() {}

    public static CompletableFuture<Void> override_reload(PreparableReloadListener self, PreparableReloadListener.SharedState state,
                                                          Executor prepare, PreparableReloadListener.PreparationBarrier barrier, Executor apply) {
        CompletableFuture<Void> f = self.reload(state, prepare, barrier, apply);
        ReloadDiagnostics.track(self.getName(), f);
        return f;
    }
}
