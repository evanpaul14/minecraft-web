package web.shim;

import net.minecraft.client.renderer.SectionOcclusionGraph;

/**
 * Yield point for the occlusion-graph rebuild on the mesher fiber: {@code runUpdates} calls {@code hasSourceDirection} for
 * each direction of each section it visits (see net_minecraft_client_renderer_SectionOcclusionGraph). Other callers pass through.
 */
public final class net_minecraft_client_renderer_SectionOcclusionGraph$Node {
    private net_minecraft_client_renderer_SectionOcclusionGraph$Node() {}

    public static boolean override_hasSourceDirection(SectionOcclusionGraph.Node self, int direction) {
        net_minecraft_TracingExecutor.meshYield();
        return self.hasSourceDirection(direction);
    }
}
