package web.shim;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * A translated shader. There is no SPIR-V: {@link #spv()} is empty and the payload is WGSL from the shaderxlat module,
 * plus the reflection shaderc/spvc would have produced. The constants are SPIRV-Cross's: resource type 1 is a uniform
 * buffer and 7 a sampled image; base types are int32 7, uint32 8, fp32 13, struct 15, sampled image 17.
 */
public final class WebSpvModule implements SpvModule {
    public static final int BASE_BOOL = 2, BASE_INT = 7, BASE_UINT = 8, BASE_FLOAT = 13, BASE_STRUCT = 15, BASE_SAMPLED_IMAGE = 17;
    public static final int RES_UNIFORM_BUFFER = 1, RES_SAMPLED_IMAGE = 7;
    public static final int DIM_2D = 1, DIM_CUBE = 3, DIM_BUFFER = 5;

    private final ShaderType type;
    private final String wgsl;
    private final Refl reflection;
    /** What the translator emitted, in WGSL binding terms; see {@link #wgsl()}. */
    final List<Res> resources = new ArrayList<>();

    /** One declared resource; {@code descriptor} is what the game assigns bindings to. */
    static final class Res {
        final String name, kind;
        final int originalBinding;
        final Descr descriptor;
        Res(String name, String kind, int originalBinding, Descr descriptor) {
            this.name = name; this.kind = kind; this.originalBinding = originalBinding; this.descriptor = descriptor;
        }
    }

    WebSpvModule(ShaderType type, String wgsl, Refl reflection) {
        this.type = type; this.wgsl = wgsl; this.reflection = reflection;
    }

    @Override public void close() {}
    @Override public ByteBuffer spv() { return ByteBuffer.allocate(0); }
    @Override public ShaderType type() { return type; }
    @Override public Reflection reflect() { return reflection; }
    @Override public Reflection getReflectionInfoIfAvailable() { return reflection; }

    /**
     * The WGSL with binding numbers remapped to what the game assigned (it renumbers descriptors through the setters on
     * {@link Reflection.Descriptor}). A descriptor bound to {@code b} takes WGSL binding {@code 2b}; a sampler paired
     * with a texture takes {@code 2b + 1}. Everything is in group 0.
     */
    public String wgsl() {
        java.util.Map<Integer, Integer> map = new java.util.HashMap<>();
        for (Res r : resources) {
            int b = r.descriptor.binding;
            map.put(r.originalBinding, 2 * b);
            if (r.kind.startsWith("texture")) map.put(r.originalBinding + 1, 2 * b + 1);
        }
        StringBuilder out = new StringBuilder(wgsl.length());
        String marker = "@binding(";
        int i = 0;
        while (true) {
            int at = wgsl.indexOf(marker, i);
            if (at < 0) { out.append(wgsl, i, wgsl.length()); break; }
            int numStart = at + marker.length();
            int numEnd = wgsl.indexOf(')', numStart);
            int orig = Integer.parseInt(wgsl.substring(numStart, numEnd));
            Integer mapped = map.get(orig);
            out.append(wgsl, i, numStart).append(mapped == null ? orig : mapped);
            i = numEnd;
        }
        return out.toString();
    }

    // ---- reflection model -------------------------------------------------------------------------------------------

    static final class Typ implements Reflection.Type {
        final int base, dims, vec;
        Typ(int base, int dims, int vec) { this.base = base; this.dims = dims; this.vec = vec; }
        @Override public int baseType() { return base; }
        @Override public int dimensions() { return dims; }
        @Override public int vectorSize() { return vec; }
        @Override public int arrayDimensions() { return 0; }
        @Override public int arrayLength(int i) { return 0; }
    }

    static final class Var implements Reflection.InterfaceVariable {
        final String name;
        final Typ type;
        int location;
        final boolean flat;
        Var(String name, Typ type, int location, boolean flat) { this.name = name; this.type = type; this.location = location; this.flat = flat; }
        @Override public String name() { return name; }
        @Override public Reflection.Type type() { return type; }
        @Override public int location() { return location; }
        @Override public void location(int l) { location = l; }
        /** 14 is SpvDecorationFlat; anything else (notably 31, Component) is absent. */
        @Override public int decoration(int d) { return d == 14 && flat ? 1 : 0; }
    }

    static final class Descr implements Reflection.Descriptor {
        final String name;
        final Typ type;
        final int resourceType;
        int binding, set;
        Descr(String name, Typ type, int resourceType, int binding) { this.name = name; this.type = type; this.resourceType = resourceType; this.binding = binding; }
        @Override public String name() { return name; }
        @Override public Reflection.Type type() { return type; }
        @Override public int resourceType() { return resourceType; }
        @Override public int descriptorSetIndex() { return set; }
        @Override public void descriptorSetIndex(int s) { set = s; }
        @Override public int binding() { return binding; }
        @Override public void binding(int b) { binding = b; }
    }

    static final class Refl implements Reflection {
        final List<InterfaceVariable> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        final List<Descriptor> descriptors = new ArrayList<>();
        @Override public List<InterfaceVariable> inputs() { return inputs; }
        @Override public List<InterfaceVariable> outputs() { return outputs; }
        @Override public List<Descriptor> descriptors(int set) { return descriptors; }
        @Override public List<Descriptor> descriptors() { return descriptors; }
        @Override public List<PushConstant> pushConstants() { return new ArrayList<>(); }
    }
}
