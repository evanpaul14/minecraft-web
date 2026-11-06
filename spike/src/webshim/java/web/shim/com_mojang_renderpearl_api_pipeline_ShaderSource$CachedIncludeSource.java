package web.shim;

import com.mojang.renderpearl.api.pipeline.ShaderSource;
import net.minecraft.resources.Identifier;

/** Include results were native shaderc structs. Here the handle indexes {@link ShaderIncludes}, which holds the text. */
public final class com_mojang_renderpearl_api_pipeline_ShaderSource$CachedIncludeSource {
    private com_mojang_renderpearl_api_pipeline_ShaderSource$CachedIncludeSource() {}

    public static ShaderSource.CachedIncludeSource override_create(Identifier id, String content) {
        return new ShaderSource.CachedIncludeSource(ShaderIncludes.put(content));
    }

    public static ShaderSource.CachedIncludeSource override_createError(String message) {
        return new ShaderSource.CachedIncludeSource(ShaderIncludes.putError(message));
    }

    public static void override_close(ShaderSource.CachedIncludeSource self) { /* texts stay cached with the source */ }
}
