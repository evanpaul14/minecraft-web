package web.shim;

import java.util.HashMap;
import java.util.List;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;

/**
 * {@code Group.getOrAddDraw} with a hash index instead of {@code drawRenderTypes.indexOf}: vanilla's linear search over every
 * render type the group has seen is quadratic in the number of distinct types, and each map in an item frame is its own type
 * (a server hub with a wall of map art: ~11% of the frame in {@code PreparedRenderType.equals}). Otherwise identical.
 * A Group lives for one {@code prepareGroup} call and its lists only grow, so one index for the current group stays in step
 * with its list; switching groups rebuilds it.
 */
public final class net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group {
    private net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group() {}

    private static List<Object> indexedList;
    private static final HashMap<PreparedRenderType, Integer> INDEX = new HashMap<>();

    @org.teavm.jso.JSBody(script = "return !!globalThis.mcwebGroupIndexOff;")
    private static native boolean indexOff();
    private static boolean off;

    private static int indexOf(List<Object> types, PreparedRenderType prepared) {
        if (types != indexedList) off = indexOff(); // globalThis.mcwebGroupIndexOff = true: vanilla's linear search, for A/B
        if (off) { indexedList = types; INDEX.clear(); return types.indexOf(prepared); }
        if (types != indexedList || INDEX.size() != types.size()) {
            INDEX.clear();
            for (int i = 0; i < types.size(); i++) INDEX.putIfAbsent((PreparedRenderType) types.get(i), i);
            indexedList = types;
        }
        Integer i = INDEX.get(prepared);
        return i == null ? -1 : i;
    }

    public static StagedVertexBuffer.Draw override_getOrAddDraw(Object self, RenderType renderType) {
        PreparedRenderType prepared = renderType.prepare();
        List<Object> types = web.shim.access.net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group.field_get_drawRenderTypes(self);
        List<Object> draws = web.shim.access.net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group.field_get_draws(self);
        int idx = web.shim.access.net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group.field_get_canReorder(self)
            && renderType.canConsolidateConsecutiveGeometry() ? indexOf(types, prepared) : -1;
        if (idx != -1) return (StagedVertexBuffer.Draw) draws.get(idx);
        boolean improved = Minecraft.getInstance().gameRenderer.useImprovedTransparency();
        VertexSorting sorting = renderType.sortOnUpload() && !improved ? RenderSystem.getProjectionType().vertexSorting() : null;
        StagedVertexBuffer.Draw draw = web.shim.access.net_minecraft_client_renderer_feature_RenderTypeFeatureRenderer$Group.field_get_stagedBuffer(self)
            .appendDraw(renderType.format(), renderType.primitiveTopology(), sorting);
        draws.add(draw);
        types.add(prepared);
        if (!off && types == indexedList && INDEX.size() == types.size() - 1) INDEX.putIfAbsent(prepared, types.size() - 1);
        return draw;
    }
}
