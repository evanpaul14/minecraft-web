package web.shim;

import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.util.ShaderCompileException;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.teavm.jso.JSBody;

/**
 * shaderc and spirv-reflect are native. GLSL goes to the shaderxlat wasm module (naga, built from upstream; see
 * tools/shaderxlat) which returns WGSL and the stage interface; {@link WebSpvModule} carries them in SPIR-V's place.
 */
public final class com_mojang_renderpearl_frontend_shaders_GlslCompiler {
    private com_mojang_renderpearl_frontend_shaders_GlslCompiler() {}

    @JSBody(params = "request", script = "return mcwebShaderTranslate(request);")
    private static native String translate(String request);

    public static SpvModule override_compileToSpv(GlslCompiler self, String name, String source, ShaderType type,
                                                  ShaderDefines defines, ShaderSource shaderSource) throws ShaderCompileException {
        StringBuilder req = new StringBuilder();
        req.append(type == ShaderType.FRAGMENT ? "fragment" : "vertex").append('\n');
        // GlslCompiler.createBaseShaderOptions always defines this one for backends with 0..1 clip depth, which WebGPU is.
        // (RENDERPEARL_EXPLICIT_DEPTH_INVARIANCE and ..._INSTANCE_INDEX_INCLUDES_BASE_INSTANCE follow device hints this one does not set.)
        int count = defines.values().size() + defines.flags().size() + 1;
        req.append(count).append('\n');
        for (java.util.Map.Entry<String, String> e : defines.values().entrySet()) req.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        for (String flag : defines.flags()) req.append(flag).append("\t1\n");
        req.append("RENDERPEARL_DEPTH_IS_ZERO_TO_ONE\t1\n");
        req.append(expandIncludes(name, source, shaderSource, 0));

        String resp = translate(req.toString());
        if (resp.startsWith("ERR\n")) throw new ShaderCompileException("Failed to compile " + name + ": " + resp.substring(4));
        return parse(type, resp);
    }

    private static String expandIncludes(String name, String source, ShaderSource shaders, int depth) throws ShaderCompileException {
        if (depth > 16) throw new ShaderCompileException("Includes nested too deeply in " + name);
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            String t = line.trim();
            if (t.startsWith("#include")) {
                String rest = t.substring("#include".length()).trim();
                char open = rest.isEmpty() ? ' ' : rest.charAt(0);
                int end = open == '<' ? rest.indexOf('>') : open == '"' ? rest.indexOf('"', 1) : -1;
                if (end < 0) throw new ShaderCompileException("Malformed include in " + name + ": " + t);
                Identifier id = Identifier.tryParse(rest.substring(1, end));
                if (id == null) throw new ShaderCompileException("Malformed include id in " + name + ": " + t);
                ShaderSource.CachedIncludeSource inc = shaders.getInclude(id);
                String text = ShaderIncludes.text(inc.includeResultPtr());
                if (text == null) {
                    String err = ShaderIncludes.error(inc.includeResultPtr());
                    throw new ShaderCompileException("Missing include " + id + " in " + name + (err == null ? "" : ": " + err));
                }
                out.append(expandIncludes(id.toString(), text, shaders, depth + 1)).append('\n');
            } else {
                out.append(line).append('\n');
            }
        }
        return out.toString();
    }

    private static WebSpvModule.Typ io(String base, int size) {
        int b = base.equals("int") ? WebSpvModule.BASE_INT : base.equals("uint") ? WebSpvModule.BASE_UINT
                : base.equals("bool") ? WebSpvModule.BASE_BOOL : WebSpvModule.BASE_FLOAT;
        return new WebSpvModule.Typ(b, 0, size);
    }

    private static WebSpvModule parse(ShaderType type, String resp) throws ShaderCompileException {
        int w = resp.indexOf("\nW\n");
        if (!resp.startsWith("OK\n") || w < 0) throw new ShaderCompileException("Bad shaderxlat response: " + resp);
        WebSpvModule.Refl refl = new WebSpvModule.Refl();
        java.util.List<WebSpvModule.Res> resources = new java.util.ArrayList<>();
        for (String line : resp.substring(3, w).split("\n")) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t");
            switch (f[0]) {
                case "D": {
                    int binding = Integer.parseInt(f[3]);
                    String kind = f[2];
                    WebSpvModule.Descr d;
                    if (kind.equals("block")) d = new WebSpvModule.Descr(f[1], new WebSpvModule.Typ(WebSpvModule.BASE_STRUCT, Integer.MAX_VALUE, 1), WebSpvModule.RES_UNIFORM_BUFFER, binding);
                    else d = new WebSpvModule.Descr(f[1], new WebSpvModule.Typ(WebSpvModule.BASE_SAMPLED_IMAGE,
                            kind.equals("textureCube") ? WebSpvModule.DIM_CUBE : kind.equals("buffer") ? WebSpvModule.DIM_BUFFER : WebSpvModule.DIM_2D, 1),
                            WebSpvModule.RES_SAMPLED_IMAGE, binding);
                    refl.descriptors.add(d);
                    resources.add(new WebSpvModule.Res(f[1], kind, binding, d));
                    break;
                }
                case "I":
                case "O": {
                    WebSpvModule.Var v = new WebSpvModule.Var(f[2], io(f[3], Integer.parseInt(f[4])), Integer.parseInt(f[1]), f[5].equals("1"));
                    (f[0].equals("I") ? refl.inputs : refl.outputs).add(v);
                    break;
                }
                default:
            }
        }
        WebSpvModule m = new WebSpvModule(type, resp.substring(w + 3), refl);
        m.resources.addAll(resources);
        return m;
    }
}
