package web.shim;

import com.mojang.renderpearl.api.pipeline.ShaderSource;

/** Include results are native shaderc structs; the web build compiles shaders elsewhere, so errors are just a null pointer. */
public final class com_mojang_renderpearl_api_pipeline_ShaderSource$CachedIncludeSource {
    private com_mojang_renderpearl_api_pipeline_ShaderSource$CachedIncludeSource() {}

    public static ShaderSource.CachedIncludeSource override_createError(String message) {
        return new ShaderSource.CachedIncludeSource(0L);
    }
}
