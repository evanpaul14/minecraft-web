package web.build;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.teavm.model.BasicBlock;
import org.teavm.model.ClassHolder;
import org.teavm.model.ClassHolderTransformer;
import org.teavm.model.ClassHolderTransformerContext;
import org.teavm.model.Instruction;
import org.teavm.model.MethodHolder;
import org.teavm.model.MethodReference;
import org.teavm.model.Program;
import org.teavm.model.ValueType;
import org.teavm.model.Variable;
import org.teavm.model.instructions.ConstructInstruction;
import org.teavm.model.instructions.InvocationType;
import org.teavm.model.instructions.InvokeInstruction;

/**
 * Convention: class {@code web.shim.java_lang_System} supplies members for {@code java.lang.System}
 * (underscores become dots). It is listed in {@code webshim-classes.txt}. For every public static method:
 * <ul>
 *   <li>{@code load(String)}: redirects static calls {@code System.load(String)} if the original is missing;</li>
 *   <li>{@code getResource(Class self, String)}: redirects instance calls, receiver passed first;</li>
 *   <li>{@code _new(long, long)}: replaces {@code new UUID(long, long)} with a factory returning the object.</li>
 * </ul>
 * A call is only redirected when TeaVM's own class cannot resolve the original member.
 */
final class RedirectTransformer implements ClassHolderTransformer {
    private static final String SHIM_PACKAGE = "web.shim.";

    /** Keyed by owner, name and parameter types only: return types of shims may be simplified. */
    private final Map<String, Redirect> staticRedirects = new HashMap<>();
    private final Map<String, Redirect> instanceRedirects = new HashMap<>();
    private final Map<String, Redirect> constructorRedirects = new HashMap<>();

    private static final class Redirect {
        final MethodReference target;
        /** true for override_ methods: redirect even when TeaVM can resolve the original. */
        final boolean force;

        Redirect(MethodReference target, boolean force) {
            this.target = target;
            this.force = force;
        }
    }

    private static String key(MethodReference ref) {
        StringBuilder sb = new StringBuilder(ref.getClassName()).append('.').append(ref.getName()).append('(');
        for (ValueType t : ref.getParameterTypes()) sb.append(t);
        return sb.append(')').toString();
    }

    RedirectTransformer(ClassLoader loader) {
        for (String shimName : readShimList(loader)) {
            try {
                register(Class.forName(shimName, false, loader));
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException("Cannot load shim class " + shimName, e);
            }
        }
    }

    private static List<String> readShimList(ClassLoader loader) {
        List<String> names = new ArrayList<>();
        try (InputStream in = loader.getResourceAsStream("webshim-classes.txt")) {
            if (in == null) return names;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("#")) names.add(line);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return names;
    }

    private void register(Class<?> shim) {
        String simple = shim.getName().substring(SHIM_PACKAGE.length());
        String owner = simple.replace('_', '.');
        for (Method m : shim.getDeclaredMethods()) {
            int mod = m.getModifiers();
            if (!Modifier.isPublic(mod) || !Modifier.isStatic(mod)) continue;
            ValueType[] params = new ValueType[m.getParameterCount()];
            for (int i = 0; i < params.length; i++) params[i] = ValueType.parse(m.getParameterTypes()[i]);
            ValueType ret = ValueType.parse(m.getReturnType());
            MethodReference target = new MethodReference(shim.getName(), m.getName(), concat(params, ret));

            String name = m.getName();
            boolean force = name.startsWith("override_");
            if (force) name = name.substring("override_".length());
            if (name.equals("_new")) {
                // new Owner(params) -> shim._new(params)
                constructorRedirects.put(key(new MethodReference(owner, "<init>", concat(params, ValueType.VOID))),
                    new Redirect(target, force));
                continue;
            }
            Redirect redirect = new Redirect(target, force);
            staticRedirects.put(key(new MethodReference(owner, name, concat(params, ret))), redirect);
            if (params.length > 0 && params[0].equals(ValueType.object(owner))) {
                ValueType[] rest = new ValueType[params.length - 1];
                System.arraycopy(params, 1, rest, 0, rest.length);
                instanceRedirects.put(key(new MethodReference(owner, name, concat(rest, ret))), redirect);
            }
        }
    }

    private static ValueType[] concat(ValueType[] a, ValueType last) {
        ValueType[] r = new ValueType[a.length + 1];
        System.arraycopy(a, 0, r, 0, a.length);
        r[a.length] = last;
        return r;
    }

    @Override
    public void transformClass(ClassHolder cls, ClassHolderTransformerContext context) {
        if (cls.getName().startsWith(SHIM_PACKAGE) || cls.getName().startsWith("org.teavm.")) return;
        for (MethodHolder method : cls.getMethods()) {
            Program program = method.getProgram();
            if (program == null) continue;
            for (int b = 0; b < program.basicBlockCount(); b++) {
                BasicBlock block = program.basicBlockAt(b);
                if (block == null) continue;
                for (Instruction insn : block) {
                    if (insn instanceof InvokeInstruction) rewrite((InvokeInstruction) insn, program, context);
                }
            }
        }
    }

    private void rewrite(InvokeInstruction inv, Program program, ClassHolderTransformerContext context) {
        MethodReference ref = inv.getMethod();
        if (ref.getName().equals("<init>")) {
            Redirect r = constructorRedirects.get(key(ref));
            if (r == null || (!r.force && resolves(ref, context))) return;
            MethodReference target = r.target;
            Variable instance = inv.getInstance();
            if (instance == null) return;
            // drop `new Owner` that produced the instance; the factory call defines it instead
            if (!deleteConstruct(program, instance, ref.getClassName())) return;
            inv.setMethod(target);
            inv.setType(InvocationType.SPECIAL);
            inv.setReceiver(instance);
            inv.setInstance(null);
            return;
        }
        if (inv.getInstance() == null) {
            Redirect r = staticRedirects.get(key(ref));
            if (r != null && (r.force || !resolves(ref, context))) inv.setMethod(r.target);
        } else {
            Redirect r = instanceRedirects.get(key(ref));
            if (r != null && (r.force || !resolves(ref, context))) {
                MethodReference target = r.target;
                List<Variable> args = new ArrayList<>();
                args.add(inv.getInstance());
                args.addAll(inv.getArguments());
                inv.setMethod(target);
                inv.setType(InvocationType.SPECIAL);
                inv.setInstance(null);
                inv.setArguments(args.toArray(new Variable[0]));
            }
        }
    }

    private static boolean resolves(MethodReference ref, ClassHolderTransformerContext context) {
        return context.getHierarchy().resolve(ref) != null;
    }

    private static boolean deleteConstruct(Program program, Variable instance, String className) {
        for (int b = 0; b < program.basicBlockCount(); b++) {
            BasicBlock block = program.basicBlockAt(b);
            if (block == null) continue;
            for (Instruction insn : block) {
                if (insn instanceof ConstructInstruction) {
                    ConstructInstruction c = (ConstructInstruction) insn;
                    if (c.getReceiver() == instance && c.getType().equals(className)) {
                        return insn.delete();
                    }
                }
            }
        }
        return false;
    }
}
