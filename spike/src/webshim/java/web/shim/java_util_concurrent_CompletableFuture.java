package web.shim;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Sends the occlusion-graph rebuild that {@code SectionOcclusionGraph.update} schedules to the mesher fiber (see
 * net_minecraft_client_renderer_SectionOcclusionGraph). Every other runAsync keeps its executor.
 */
public final class java_util_concurrent_CompletableFuture {
    private java_util_concurrent_CompletableFuture() {}

    public static CompletableFuture<Void> override_runAsync(Runnable task, Executor executor) {
        if (net_minecraft_client_renderer_SectionOcclusionGraph.inUpdate && net_minecraft_TracingExecutor.meshing()) {
            return CompletableFuture.runAsync(net_minecraft_TracingExecutor.timedOcclusion(task), net_minecraft_TracingExecutor::executeFirst);
        }
        return CompletableFuture.runAsync(task, executor);
    }
}
