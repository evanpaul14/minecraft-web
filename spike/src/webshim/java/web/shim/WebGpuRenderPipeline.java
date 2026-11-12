package web.shim;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BlendEquation;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;

/**
 * A pipeline description handed to the host. The host builds the bind group layout (binding scheme: a uniform at index b
 * is WGSL binding 2b, its sampler 2b+1; see {@link WebSpvModule#wgsl()}) and the GPURenderPipeline itself lazily, once the
 * render pass says which attachment formats it needs.
 */
public final class WebGpuRenderPipeline implements BackendRenderPipeline {
    public final CreateInfo info;
    /** Host handle, or -1 when there is no GPU or the pipeline cannot be expressed. */
    public final int hostId;
    private boolean closed;

    public WebGpuRenderPipeline(CreateInfo info) {
        this.info = info;
        this.hostId = create(info);
    }

    static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.append('"').toString();
    }

    private static int create(CreateInfo info) {
        WebSpvModule vs = null, fs = null;
        for (var s : info.shaders()) {
            if (!(s.module() instanceof WebSpvModule m)) continue;
            if (m.type() == ShaderType.VERTEX) vs = m; else if (m.type() == ShaderType.FRAGMENT) fs = m;
        }
        if (vs == null || fs == null) return -1;
        if (info.pushConstantsSize() > 0) System.out.println("[gpu] " + info.name() + ": push constants (" + info.pushConstantsSize() + " bytes) are not supported");
        StringBuilder j = new StringBuilder("{\"name\":").append(q(info.name()));
        j.append(",\"vs\":{\"code\":").append(q(vs.wgsl())).append("},\"fs\":{\"code\":").append(q(fs.wgsl())).append("},\"uniforms\":[");
        var us = info.uniforms();
        for (int i = 0; i < us.size(); i++) {
            var u = us.get(i);
            String kind = switch (u.type().name()) { case "UNIFORM_BUFFER" -> "ubo"; case "TEXEL_BUFFER" -> "texel"; default -> "tex"; };
            // shaderxlat decodes texel buffers as one signed byte per texel (the only one in 26.3 is CloudFaces, R8_SINT).
            if (kind.equals("texel") && (u.gpuFormat() == null || !u.gpuFormat().name().equals("R8_SINT")))
                System.out.println("[gpu] " + info.name() + ": texel buffer " + u.name() + " is " + u.gpuFormat() + "; the shader reads it as R8_SINT");
            if (i > 0) j.append(',');
            j.append("{\"b\":").append(i).append(",\"name\":").append(q(u.name())).append(",\"kind\":\"").append(kind).append("\"}");
        }
        j.append("],\"vbufs\":[");
        var vbs = info.vertexBuffers();
        for (int i = 0; i < vbs.size(); i++) {
            var vb = vbs.get(i);
            if (i > 0) j.append(',');
            j.append("{\"slot\":").append(vb.bufferSlot()).append(",\"stride\":").append(vb.stride())
                .append(",\"step\":\"").append(vb.stepRate() > 0 ? "instance" : "vertex").append("\",\"attrs\":[");
            boolean first = true;
            for (var a : info.attribBindings()) {
                if (a.bufferSlot() != vb.bufferSlot()) continue;
                if (!first) j.append(',');
                first = false;
                j.append("{\"loc\":").append(a.location()).append(",\"off\":").append(a.offset()).append(",\"fmt\":\"").append(vertexFormat(a.format())).append("\"}");
            }
            j.append("]}");
        }
        j.append("],\"depth\":");
        var ds = info.depthStencilState();
        if (ds == null) j.append("null");
        else j.append("{\"test\":\"").append(compare(ds.depthTest().name())).append("\",\"write\":").append(ds.writeDepth())
            .append(",\"bias\":").append(Math.round(ds.depthBiasConstant())).append(",\"slope\":").append(ds.depthBiasScaleFactor()).append('}');
        j.append(",\"cull\":").append(info.cull()).append(",\"topo\":\"").append(topology(info.primitiveTopology().name())).append('"');
        // WebGPU has no fans: the host draws them as indexed triangle lists (web-host.js passDraw).
        if (info.primitiveTopology().name().endsWith("TRIANGLE_FAN")) j.append(",\"fan\":true");
        j.append(",\"targets\":[");
        var ts = info.colorTargetStates();
        for (int i = 0; i < ts.size(); i++) {
            ColorTargetState t = ts.get(i);
            int mask = (t.writeRed() ? 1 : 0) | (t.writeGreen() ? 2 : 0) | (t.writeBlue() ? 4 : 0) | (t.writeAlpha() ? 8 : 0);
            if (i > 0) j.append(',');
            j.append("{\"mask\":").append(mask).append(",\"blend\":");
            if (t.blendFunction().isPresent()) {
                BlendFunction f = t.blendFunction().get();
                j.append("{\"color\":").append(equation(f.color())).append(",\"alpha\":").append(equation(f.alpha())).append('}');
            } else j.append("null");
            j.append('}');
        }
        j.append("]}");
        return WebHost.pipeCreate(j.toString());
    }

    private static String equation(BlendEquation e) {
        return "{\"srcFactor\":\"" + factor(e.sourceFactor().name()) + "\",\"dstFactor\":\"" + factor(e.destFactor().name()) + "\",\"operation\":\"" + op(e.op().name()) + "\"}";
    }

    private static String factor(String n) {
        return switch (n) {
            case "CONSTANT_ALPHA", "CONSTANT_COLOR" -> "constant";
            case "ONE_MINUS_CONSTANT_ALPHA", "ONE_MINUS_CONSTANT_COLOR" -> "one-minus-constant";
            case "DST_ALPHA" -> "dst-alpha";
            case "DST_COLOR" -> "dst";
            case "ONE_MINUS_DST_ALPHA" -> "one-minus-dst-alpha";
            case "ONE_MINUS_DST_COLOR" -> "one-minus-dst";
            case "ONE_MINUS_SRC_ALPHA" -> "one-minus-src-alpha";
            case "ONE_MINUS_SRC_COLOR" -> "one-minus-src";
            case "SRC_ALPHA" -> "src-alpha";
            case "SRC_ALPHA_SATURATE" -> "src-alpha-saturated";
            case "SRC_COLOR" -> "src";
            case "ZERO" -> "zero";
            default -> "one";
        };
    }

    private static String op(String n) {
        return switch (n) {
            case "SUBTRACT" -> "subtract";
            case "REVERSE_SUBTRACT" -> "reverse-subtract";
            case "MIN" -> "min";
            case "MAX" -> "max";
            default -> "add";
        };
    }

    static String compare(String n) {
        return switch (n) {
            case "LESS_THAN" -> "less";
            case "LESS_THAN_OR_EQUAL" -> "less-equal";
            case "EQUAL" -> "equal";
            case "NOT_EQUAL" -> "not-equal";
            case "GREATER_THAN_OR_EQUAL" -> "greater-equal";
            case "GREATER_THAN" -> "greater";
            case "NEVER_PASS" -> "never";
            default -> "always";
        };
    }

    private static String topology(String n) {
        return switch (n) {
            case "LINES", "DEBUG_LINES" -> "line-list";
            case "DEBUG_LINE_STRIP" -> "line-strip";
            case "POINTS" -> "point-list";
            case "TRIANGLE_STRIP" -> "triangle-strip";
            default -> "triangle-list"; // QUADS arrive as indexed triangles; fans are re-indexed by the host ("fan")
        };
    }

    /** WebGPU vertex format for a GpuFormat name such as RGBA8_UNORM or RG32_FLOAT; 3-component 8/16-bit formats pad to 4. */
    static String vertexFormat(GpuFormat f) {
        String n = f.name();
        if (n.equals("RGB10A2_UNORM")) return "unorm10-10-10-2";
        int i = 0;
        while (i < n.length() && "RGBA".indexOf(n.charAt(i)) >= 0) i++;
        int comps = i;
        int j = i;
        while (j < n.length() && Character.isDigit(n.charAt(j))) j++;
        int bits = Integer.parseInt(n.substring(i, j));
        String kind = n.substring(j + 1).toLowerCase();
        if (comps == 3 && bits < 32) comps = 4;
        if (comps == 1 && bits < 32) comps = 2;
        return kind + bits + (comps > 1 ? "x" + comps : "");
    }

    @Override public boolean isClosed() { return closed; }
    @Override public void close() { closed = true; }
}
