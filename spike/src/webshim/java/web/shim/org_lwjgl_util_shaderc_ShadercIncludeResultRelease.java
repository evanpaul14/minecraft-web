package web.shim;

import org.lwjgl.util.shaderc.ShadercIncludeResultRelease;
import org.lwjgl.util.shaderc.ShadercIncludeResultReleaseI;

/** shaderc callbacks are native function pointers; GlslCompiler's constructor only stores the result. Shader compilation itself is replaced in the pipeline step. */
public final class org_lwjgl_util_shaderc_ShadercIncludeResultRelease {
    private org_lwjgl_util_shaderc_ShadercIncludeResultRelease() {}

    public static ShadercIncludeResultRelease override_create(ShadercIncludeResultReleaseI fn) { return null; }
}
