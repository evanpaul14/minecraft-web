package web.shim;

import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;

/**
 * The full occlusion-graph rebuild ({@code scheduleFullUpdate}, a breadth-first walk over every section in view distance)
 * goes to {@code Util.backgroundExecutor()} on the JVM; the inline pools here ran it inside the frame each time the camera
 * entered a new section (every 16 blocks, vertically too: caves). While {@code update} runs, the shim's
 * java_util_concurrent_CompletableFuture.runAsync sends that rebuild to the mesher fiber instead (see net_minecraft_TracingExecutor).
 * Vanilla builds the new graph off-thread and swaps it in when done, so running it in slices between frames is safe.
 */
public final class net_minecraft_client_renderer_SectionOcclusionGraph {
    private net_minecraft_client_renderer_SectionOcclusionGraph() {}

    static boolean inUpdate;

    public static void override_update(SectionOcclusionGraph self, CameraRenderState camera, int renderDistance,
            ChunkLoadingRenderState chunks) {
        inUpdate = true;
        try {
            self.update(camera, renderDistance, chunks);
        } finally {
            inUpdate = false;
        }
    }
}
