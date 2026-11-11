package web.shim.access;

import java.util.List;
import net.minecraft.client.renderer.StagedVertexBuffer;

/** Bridges to the package-private {@code RenderTypeFeatureRenderer.Group} (receiver passed as Object). Never executed. */
public final class net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group {
    private net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group() {}

    public static native boolean field_get_canReorder(Object self);
    public static native StagedVertexBuffer field_get_stagedBuffer(Object self);
    public static native List<Object> field_get_draws(Object self);
    public static native List<Object> field_get_drawRenderTypes(Object self);
}
