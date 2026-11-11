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
import org.teavm.model.instructions.ExitInstruction;
import org.teavm.model.instructions.InvokeInstruction;
import org.teavm.model.instructions.RaiseInstruction;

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
    private static final String ACCESS_PACKAGE = SHIM_PACKAGE + "access.";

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

    /**
     * Owners whose members are not callable here (signature-polymorphic or reflective-handle APIs). Every
     * call on them is retargeted to {@code web.shim.Unsupported.kill<R>(Object)} with R the call's return kind,
     * so the class graph behind them is never analysed. Callers are expected to guard with try/catch.
     */
    private static final java.util.Set<String> KILL_OWNERS = new java.util.HashSet<>(java.util.Arrays.asList(
        "java.lang.invoke.VarHandle", "java.lang.invoke.MethodHandle", "java.lang.invoke.MethodHandles$Lookup",
        "java.lang.invoke.MethodType", "java.lang.invoke.MethodHandles"));

    /** class name -> method names ("*" = all methods) whose bodies get replaced; value true = throw, false = empty. */
    private final Map<String, Map<String, Boolean>> stubs = new HashMap<>();
    /** Class-name prefixes (from {@code pkg.*} lines) mapped to the stub mode for their classes' methods. */
    private final Map<String, Boolean> prefixStubs = new HashMap<>();
    /** Classes whose superclass is also reset to Object (a `kill` line), so a missing parent is no longer referenced. */
    private final java.util.Set<String> orphans = new java.util.HashSet<>();

    RedirectTransformer(ClassLoader loader) {
        readStubs(loader);
        for (String shimName : readShimList(loader)) {
            try {
                register(Class.forName(shimName, false, loader));
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException("Cannot load shim class " + shimName, e);
            }
        }
    }

    /**
     * Lines of webshim-stubs.txt: {@code throw pkg.Cls}, {@code throw pkg.Cls.method}, {@code empty pkg.Cls.method}.
     * {@code throw} bodies raise UnsupportedOperationException; {@code empty} bodies return immediately (void only).
     */
    private void readStubs(ClassLoader loader) {
        try (InputStream in = loader.getResourceAsStream("webshim-stubs.txt")) {
            if (in == null) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\s+");
                boolean kill = parts[0].equals("kill");
                boolean doThrow = parts[0].equals("throw") || kill;
                if (!doThrow && !parts[0].equals("empty")) throw new IllegalStateException("bad stub line: " + line);
                String target = parts[1];
                if (target.endsWith("*")) {
                    prefixStubs.put(target.substring(0, target.length() - 1), doThrow);
                    continue;
                }
                if (kill) orphans.add(target);
                String cls = target;
                String method = "*";
                int paren = target.lastIndexOf('.');
                // a method segment starts with a lower-case letter or '<' and follows the last '.'
                if (paren > 0) {
                    String tail = target.substring(paren + 1);
                    if (tail.startsWith("<") || tail.startsWith("lambda$") || Character.isLowerCase(tail.charAt(0))) {
                        cls = target.substring(0, paren);
                        method = tail;
                    }
                }
                stubs.computeIfAbsent(cls, k -> new HashMap<>()).put(method, doThrow);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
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
            // A forced shim may take the receiver as Object when the owner class is not accessible from web.shim.
            if (params.length > 0 && (params[0].equals(ValueType.object(owner))
                || (force && params[0].equals(ValueType.object("java.lang.Object"))))) {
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
        if (cls.getName().equals("org.teavm.runtime.Fiber$PlatformObject")
            || cls.getName().equals("org.teavm.runtime.Fiber$PlatformFunction")
            || cls.getName().equals("org.teavm.runtime.Fiber$PlatformException")) {
            // WasmGC maps these to anyref/funcref/exnref, so their constructors (which call Object.<init> on `this`)
            // fail validation whenever something makes them reachable (here: reflection metadata over the whole game).
            for (MethodHolder m : cls.getMethods()) {
                if (m.getName().equals("<init>") && m.getProgram() != null) replaceBody(m, false);
            }
            return;
        }
        if (cls.getName().equals("org.teavm.runtime.Fiber")) {
            if (System.getProperty("mcweb.jspi") != null) enableJspi(cls, context);
            redirectFiberGrowth(cls);
            if (CLINIT_DENY != null) guardFiberSuspend(cls);
            return;
        }
        if (isSyncClinitClass(cls.getName())) guardClinit(cls);
        if (CLINIT_DENY != null) guardSyncMethods(cls);
        if (cls.getName().startsWith(SHIM_PACKAGE) && !cls.getName().startsWith(ACCESS_PACKAGE)) {
            rewriteAccessCalls(cls, context);
            return;
        }
        if (cls.getName().startsWith(SHIM_PACKAGE) || cls.getName().startsWith("org.teavm.")) return;
        Map<String, Boolean> classStubs = stubs.get(cls.getName());
        if (classStubs == null) {
            for (Map.Entry<String, Boolean> e : prefixStubs.entrySet()) {
                if (cls.getName().startsWith(e.getKey())) {
                    classStubs = java.util.Collections.singletonMap("*", e.getValue());
                    break;
                }
            }
        }
        if (orphans.contains(cls.getName())) cls.setParent("java.lang.Object");
        for (MethodHolder method : cls.getMethods()) {
            Program program = method.getProgram();
            if (program == null) {
                stubNative(cls, method);
                continue;
            }
            if (isObjectVirtual(method)) {
                // TeaVM's monitorEnter is a suspension point, and a virtual call is async when any override is. Synchronized
                // overrides of fillInStackTrace/toString/equals/hashCode (Hashtable, Guava and fastutil Synchronized*, ICU
                // DecimalFormat, game exceptions) therefore make `new Throwable` async (Class.getName -> StringBuilder ->
                // toString). Fiber.push then needs Arrays.copyOf, which is async via the exception constructors: infinite
                // recursion. These critical sections never suspend, so dropping the lock is safe on the cooperative scheduler.
                method.getModifiers().remove(org.teavm.model.ElementModifier.SYNCHRONIZED);
                stripMonitors(program);
            }
            if (classStubs != null) {
                Boolean mode = classStubs.get(method.getName());
                if (mode == null) mode = classStubs.get("*");
                if (mode != null && replaceBody(method, mode)) continue;
            }
            for (int b = 0; b < program.basicBlockCount(); b++) {
                BasicBlock block = program.basicBlockAt(b);
                if (block == null) continue;
                for (Instruction insn : block) {
                    if (insn instanceof InvokeInstruction) rewrite((InvokeInstruction) insn, program, context);
                }
            }
        }
    }

    // Sync class initializers (see the mcweb AsyncMethodFinder patch and web.shim.ClinitGuard). Same rule as the patch: the
    // property names the deny-list file; build.gradle.kts sets it.
    private static final java.util.Set<String> CLINIT_DENY = readClinitDeny();

    private static java.util.Set<String> readClinitDeny() {
        String path = System.getProperty("mcweb.clinitSync");
        if (path == null) return null;
        java.util.Set<String> deny = new java.util.HashSet<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(path))) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("#")) deny.add(line);
            }
        } catch (java.io.IOException e) {
            throw new RuntimeException("mcweb.clinitSync: cannot read " + path, e);
        }
        return deny;
    }

    // Library and game classes: everything except the class library (java.*, javax.*, jdk.*, sun.*), TeaVM and our shims
    // (web.*). JDK-side initializers stay async: TeaVM's own runtime may legitimately block in them.
    private static boolean isRuntimeClass(String className) {
        return className.startsWith("java.") || className.startsWith("javax.") || className.startsWith("jdk.")
                || className.startsWith("sun.") || className.startsWith("org.teavm.") || className.startsWith("web.");
    }

    private static boolean isSyncClinitClass(String className) {
        return CLINIT_DENY != null && !isRuntimeClass(className)
            && !CLINIT_DENY.contains(className);
    }

    private static final MethodReference GUARD_ENTER = new MethodReference("web.shim.ClinitGuard", "enter",
        ValueType.object("java.lang.String"), ValueType.VOID);
    private static final MethodReference GUARD_EXIT = new MethodReference("web.shim.ClinitGuard", "exit", ValueType.VOID);
    private static final MethodReference GUARD_CHECK = new MethodReference("web.shim.ClinitGuard", "check", ValueType.VOID);

    /**
     * Sync methods besides class initializers (same rule as the AsyncMethodFinder patch, which keeps them out of the async set
     * and stops them making their callers async): Throwable's constructors, every fillInStackTrace() and toString() override,
     * and Formatter.format. Through the imprecise call graph (fillInStackTrace -> Class.getName -> toString -> ... -> some
     * lazy init that may block) they were async, which made every method that can throw or build an error message async:
     * Holder.value, Level.dimensionType, PalettedContainer.get (Validate.inclusiveBetween -> String.format), String(char[],
     * int, int) (its bounds-check exception). A label "Class.method" in clinit-sync-deny.txt restores one.
     */
    static boolean isSyncMethod(String className, String name, String desc) {
        if (CLINIT_DENY == null || CLINIT_DENY.contains(className + "." + name)) return false;
        return (className.equals("java.lang.Throwable") && name.equals("<init>"))
            || (name.equals("fillInStackTrace") && desc.equals("()Ljava/lang/Throwable;"))
            || (name.equals("toString") && desc.equals("()Ljava/lang/String;"))
            || (className.equals("java.util.Formatter") && name.equals("format"));
    }

    private static void guardSyncMethods(ClassHolder cls) {
        for (MethodHolder method : cls.getMethods()) {
            if (method.getProgram() != null && isSyncMethod(cls.getName(), method.getName(),
                    method.getDescriptor().toString().substring(method.getName().length()))) {
                guardMethod(method, cls.getName() + "." + method.getName());
            }
        }
    }

    /** ClinitGuard.enter(name) at the start of the class initializer, ClinitGuard.exit() before each return. */
    private static void guardClinit(ClassHolder cls) {
        MethodHolder clinit = cls.getMethod(new org.teavm.model.MethodDescriptor("<clinit>", ValueType.VOID));
        if (clinit == null || clinit.getProgram() == null) return;
        guardMethod(clinit, cls.getName());
    }

    private static void guardMethod(MethodHolder methodHolder, String label) {
        Program program = methodHolder.getProgram();
        for (int b = 0; b < program.basicBlockCount(); b++) {
            BasicBlock block = program.basicBlockAt(b);
            if (block == null) continue;
            List<Instruction> exits = new ArrayList<>();
            for (Instruction insn : block) if (insn instanceof ExitInstruction) exits.add(insn);
            for (Instruction insn : exits) {
                InvokeInstruction exit = new InvokeInstruction();
                exit.setType(InvocationType.SPECIAL);
                exit.setMethod(GUARD_EXIT);
                insn.insertPrevious(exit);
            }
        }
        // Exception-safe: a catch-all handler on every block calls exit() and rethrows, so an exception that leaves the method
        // (a toString that throws and is caught by the caller) does not leave the guard depth raised.
        int original = program.basicBlockCount();
        BasicBlock handler = program.createBasicBlock();
        Variable exc = program.createVariable();
        handler.setExceptionVariable(exc);
        InvokeInstruction exitOnThrow = new InvokeInstruction();
        exitOnThrow.setType(InvocationType.SPECIAL);
        exitOnThrow.setMethod(GUARD_EXIT);
        handler.add(exitOnThrow);
        RaiseInstruction rethrow = new RaiseInstruction();
        rethrow.setException(exc);
        handler.add(rethrow);
        for (int b = 0; b < original; b++) {
            BasicBlock block = program.basicBlockAt(b);
            if (block == null) continue;
            org.teavm.model.TryCatchBlock tcb = new org.teavm.model.TryCatchBlock();
            tcb.setHandler(handler);
            block.getTryCatchBlocks().add(tcb);
        }
        BasicBlock first = program.basicBlockAt(0);
        Variable name = program.createVariable();
        org.teavm.model.instructions.StringConstantInstruction str = new org.teavm.model.instructions.StringConstantInstruction();
        str.setConstant(label);
        str.setReceiver(name);
        InvokeInstruction enter = new InvokeInstruction();
        enter.setType(InvocationType.SPECIAL);
        enter.setMethod(GUARD_ENTER);
        enter.setArguments(name);
        first.addFirst(enter);
        first.addFirst(str);
    }

    /** JSPI mode (default; not with -Pcoroutines): the patched Fiber.jspiMode() returns true (see teavm-patch Fiber.java). */
    private static void enableJspi(ClassHolder cls, ClassHolderTransformerContext context) {
        MethodHolder mode = cls.getMethod(new org.teavm.model.MethodDescriptor("jspiMode", ValueType.BOOLEAN));
        if (mode == null) throw new IllegalStateException("JSPI mode needs the patched org.teavm.runtime.Fiber (tools/build-teavm-patch.sh)");
        org.teavm.model.emit.ProgramEmitter pe = org.teavm.model.emit.ProgramEmitter.create(mode, context.getHierarchy());
        pe.constant(1).returnValue();
    }

    /** ClinitGuard.check() at the start of Fiber.suspend: a suspension inside a sync class initializer fails loudly. */
    private static void guardFiberSuspend(ClassHolder cls) {
        for (MethodHolder method : cls.getMethods()) {
            if (!method.getName().equals("suspend") || method.getProgram() == null) continue;
            InvokeInstruction check = new InvokeInstruction();
            check.setType(InvocationType.SPECIAL);
            check.setMethod(GUARD_CHECK);
            method.getProgram().basicBlockAt(0).addFirst(check);
        }
    }

    /** Fiber.push(...) grows its value stacks with Arrays.copyOf; see web.shim.FiberGrow for why that must not suspend. */
    private void redirectFiberGrowth(ClassHolder cls) {
        for (MethodHolder method : cls.getMethods()) {
            Program program = method.getProgram();
            if (program == null) continue;
            for (int b = 0; b < program.basicBlockCount(); b++) {
                BasicBlock block = program.basicBlockAt(b);
                if (block == null) continue;
                for (Instruction insn : block) {
                    if (!(insn instanceof InvokeInstruction)) continue;
                    InvokeInstruction inv = (InvokeInstruction) insn;
                    MethodReference ref = inv.getMethod();
                    if (!ref.getClassName().equals("java.util.Arrays") || !ref.getName().equals("copyOf")
                        || ref.parameterCount() != 2) continue;
                    ValueType arg = ref.parameterType(0);
                    String name;
                    ValueType ret;
                    if (arg.equals(ValueType.arrayOf(ValueType.INTEGER))) { name = "growInt"; ret = arg; }
                    else if (arg.equals(ValueType.arrayOf(ValueType.LONG))) { name = "growLong"; ret = arg; }
                    else if (arg.equals(ValueType.arrayOf(ValueType.FLOAT))) { name = "growFloat"; ret = arg; }
                    else if (arg.equals(ValueType.arrayOf(ValueType.DOUBLE))) { name = "growDouble"; ret = arg; }
                    else { name = "growObject"; arg = ValueType.arrayOf(ValueType.object("java.lang.Object")); ret = arg; }
                    inv.setMethod(new MethodReference(SHIM_PACKAGE + "FiberGrow", name, arg, ValueType.INTEGER, ret));
                    inv.setType(InvocationType.SPECIAL);
                }
            }
        }
    }

    private static boolean isObjectVirtual(MethodHolder m) {
        String n = m.getName();
        int c = m.parameterCount();
        return c == 0 && (n.equals("fillInStackTrace") || n.equals("toString") || n.equals("hashCode"))
            || c == 1 && n.equals("equals");
    }

    private static void stripMonitors(Program program) {
        for (int b = 0; b < program.basicBlockCount(); b++) {
            BasicBlock block = program.basicBlockAt(b);
            if (block == null) continue;
            List<Instruction> dead = new ArrayList<>();
            for (Instruction insn : block) {
                if (insn instanceof org.teavm.model.instructions.MonitorEnterInstruction
                    || insn instanceof org.teavm.model.instructions.MonitorExitInstruction) dead.add(insn);
            }
            for (Instruction insn : dead) insn.delete();
        }
    }

    /**
     * Access bridges: shim code cannot name private game members, so it calls a native stub declared in
     * {@code web.shim.access.<Owner>} (class name = owner with dots as underscores). {@code foo(Owner self, args)} becomes
     * the instance call {@code self.foo(args)} (invokespecial when private); {@code static_foo(args)} becomes the static call
     * {@code Owner.foo(args)}; {@code _new(args)} becomes {@code new Owner(args)}. Nested owners keep their {@code $}
     * ({@code access.pkg_Outer$Inner}), so private nested types the shim cannot name are reachable: the stub passes them as
     * Object, and receivers/values are cast back to the real type for WasmGC. The stubs themselves are never executed.
     */
    private void rewriteAccessCalls(ClassHolder cls, ClassHolderTransformerContext context) {
        for (MethodHolder method : cls.getMethods()) {
            Program program = method.getProgram();
            if (program == null) continue;
            for (int b = 0; b < program.basicBlockCount(); b++) {
                BasicBlock block = program.basicBlockAt(b);
                if (block == null) continue;
                List<InvokeInstruction> fieldOps = new ArrayList<>();
                List<InvokeInstruction> newOps = new ArrayList<>();
                List<InvokeInstruction> castSelf = new ArrayList<>();
                for (Instruction insn : block) {
                    if (!(insn instanceof InvokeInstruction)) continue;
                    InvokeInstruction inv = (InvokeInstruction) insn;
                    MethodReference ref = inv.getMethod();
                    if (!ref.getClassName().startsWith(ACCESS_PACKAGE)) continue;
                    if (ref.getName().startsWith("field_get_") || ref.getName().startsWith("field_set_")) { fieldOps.add(inv); continue; }
                    if (ref.getName().equals("_new")) { newOps.add(inv); continue; }
                    String owner = ref.getClassName().substring(ACCESS_PACKAGE.length()).replace('_', '.');
                    ValueType[] params = ref.getParameterTypes();
                    if (ref.getName().startsWith("static_")) {
                        inv.setMethod(new MethodReference(owner, ref.getName().substring("static_".length()),
                            concat(params, ref.getReturnType())));
                        inv.setType(InvocationType.SPECIAL);
                        continue;
                    }
                    List<Variable> args = new ArrayList<>(inv.getArguments());
                    Variable self = args.remove(0);
                    ValueType[] rest = new ValueType[params.length - 1];
                    System.arraycopy(params, 1, rest, 0, rest.length);
                    MethodReference target = new MethodReference(owner, ref.getName(), concat(rest, ref.getReturnType()));
                    org.teavm.model.MethodReader resolved = context.getHierarchy().resolve(target);
                    boolean priv = resolved != null && resolved.getLevel() == org.teavm.model.AccessLevel.PRIVATE;
                    inv.setMethod(target);
                    inv.setType(priv ? InvocationType.SPECIAL : InvocationType.VIRTUAL);
                    inv.setInstance(self);
                    inv.setArguments(args.toArray(new Variable[0]));
                    if (!params[0].equals(ValueType.object(owner))) castSelf.add(inv);
                }
                for (InvokeInstruction inv : castSelf) {
                    inv.setInstance(weakCast(program, inv, inv.getInstance(), ValueType.object(inv.getMethod().getClassName())));
                }
                for (InvokeInstruction inv : fieldOps) rewriteFieldAccess(inv, program, context);
                for (InvokeInstruction inv : newOps) rewriteAccessNew(inv, program);
            }
        }
    }

    /** {@code access.Owner._new(args)} -> {@code new Owner(args)}; the stub's return type is ignored. */
    private static void rewriteAccessNew(InvokeInstruction inv, Program program) {
        String owner = inv.getMethod().getClassName().substring(ACCESS_PACKAGE.length()).replace('_', '.');
        Variable obj = inv.getReceiver() != null ? inv.getReceiver() : program.createVariable();
        ConstructInstruction c = new ConstructInstruction();
        c.setType(owner);
        c.setReceiver(obj);
        c.setLocation(inv.getLocation());
        inv.insertPrevious(c);
        inv.setMethod(new MethodReference(owner, "<init>", concat(inv.getMethod().getParameterTypes(), ValueType.VOID)));
        inv.setType(InvocationType.SPECIAL);
        inv.setInstance(obj);
        inv.setReceiver(null);
    }

    /** Inserts {@code (T) v} before {@code at} and returns the cast variable (weak: no runtime check, WasmGC typing only). */
    private static Variable weakCast(Program program, Instruction at, Variable v, ValueType t) {
        Variable out = program.createVariable();
        org.teavm.model.instructions.CastInstruction cast = new org.teavm.model.instructions.CastInstruction();
        cast.setValue(v);
        cast.setReceiver(out);
        cast.setTargetType(t);
        cast.setWeak(true);
        cast.setLocation(at.getLocation());
        at.insertPrevious(cast);
        return out;
    }

    /**
     * {@code field_get_foo(Owner self)} becomes the field read {@code self.foo}; {@code field_set_foo(Owner self, T v)} becomes
     * {@code self.foo = v}. The field's declared type is taken from the owner class, so the stub's types only need to be compatible.
     */
    private void rewriteFieldAccess(InvokeInstruction inv, Program program, ClassHolderTransformerContext context) {
        MethodReference ref = inv.getMethod();
        String owner = ref.getClassName().substring(ACCESS_PACKAGE.length()).replace('_', '.');
        boolean get = ref.getName().startsWith("field_get_");
        String name = ref.getName().substring("field_get_".length());
        org.teavm.model.ClassReader ownerClass = context.getHierarchy().getClassSource().get(owner);
        org.teavm.model.FieldReader field = ownerClass == null ? null : ownerClass.getField(name);
        if (field == null) throw new IllegalStateException("access bridge: no field " + owner + "." + name);
        org.teavm.model.FieldReference fref = field.getReference();
        // A receiver passed as Object (private nested owners the shim cannot name) is cast back for WasmGC.
        Variable self = inv.getArguments().get(0);
        if (!ref.parameterType(0).equals(ValueType.object(owner))) self = weakCast(program, inv, self, ValueType.object(owner));
        Instruction replacement;
        if (get) {
            org.teavm.model.instructions.GetFieldInstruction g = new org.teavm.model.instructions.GetFieldInstruction();
            g.setInstance(self);
            g.setField(fref);
            g.setFieldType(field.getType());
            g.setReceiver(inv.getReceiver());
            replacement = g;
        } else {
            org.teavm.model.instructions.PutFieldInstruction p = new org.teavm.model.instructions.PutFieldInstruction();
            p.setInstance(self);
            p.setField(fref);
            p.setFieldType(field.getType());
            Variable value = inv.getArguments().get(1);
            ValueType declared = inv.getMethod().parameterType(1);
            if (field.getType() instanceof ValueType.Object && !field.getType().equals(declared)) {
                value = weakCast(program, inv, value, field.getType());
            }
            p.setValue(value);
            replacement = p;
        }
        replacement.setLocation(inv.getLocation());
        inv.replace(replacement);
    }

    private void rewrite(InvokeInstruction inv, Program program, ClassHolderTransformerContext context) {
        MethodReference ref = inv.getMethod();
        if (ref.getName().equals("<init>")) {
            boolean resolved = resolves(ref, context);
            Redirect r = constructorRedirects.get(key(ref));
            // override__new forces the factory even when TeaVM has the constructor (e.g. to swap in a fixed subclass).
            if (resolved && (r == null || !r.force)) return;
            if (r == null) {
                aliasSuperConstructor(inv, ref);
                return;
            }
            MethodReference target = r.target;
            Variable instance = inv.getInstance();
            if (instance == null) return;
            // drop `new Owner` that produced the instance; the factory call defines it instead. A super(...) call from a
            // subclass constructor has no `new` to drop; a resolvable one is left alone.
            if (!deleteConstruct(program, instance, ref.getClassName())) {
                if (!resolved) aliasSuperConstructor(inv, ref);
                return;
            }
            inv.setMethod(target);
            inv.setType(InvocationType.SPECIAL);
            inv.setReceiver(instance);
            inv.setInstance(null);
            return;
        }
        if (KILL_OWNERS.contains(ref.getClassName()) && !resolves(ref, context)) {
            Variable self = inv.getInstance();
            String k = kind(ref.getReturnType());
            if (self != null) {
                inv.setMethod(new MethodReference("web.shim.Unsupported", "kill" + k,
                    ValueType.object("java.lang.Object"), returnType(ref.getReturnType())));
                inv.setInstance(null);
                inv.setArguments(self);
            } else {
                inv.setMethod(new MethodReference("web.shim.Unsupported", "killStatic" + k, returnType(ref.getReturnType())));
                inv.setArguments(new Variable[0]);
            }
            inv.setType(InvocationType.SPECIAL);
            // The kill stub returns Object; WasmGC validation rejects it where e.g. a MethodHandles$Lookup is expected.
            castResult(inv, program, ref.getReturnType());
            return;
        }
        if (inv.getInstance() == null) {
            Redirect r = staticRedirects.get(key(ref));
            if (r != null && (r.force || !resolves(ref, context))) {
                inv.setMethod(r.target);
                castResult(inv, program, ref.getReturnType());
            }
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
                castResult(inv, program, ref.getReturnType());
            }
        }
    }

    /**
     * Shims may return Object for types TeaVM lacks; WasmGC validation rejects an Object where e.g. a
     * MethodHandles$Lookup is expected, so cast the redirected call's result back to the original return type.
     */
    private static void castResult(InvokeInstruction inv, Program program, ValueType original) {
        if (inv.getReceiver() == null || !(original instanceof ValueType.Object)
            || ((ValueType.Object) original).getClassName().equals("java.lang.Object")) return;
        // TeaVM's ConcurrentHashMap has no KeySetView; the shim returns a plain Set, which can never pass this cast
        // (netty's ChannelInitializer calls newKeySet(), and the cast threw ClassCastException at world creation).
        if (((ValueType.Object) original).getClassName().endsWith("$KeySetView")) return;
        ValueType actual = inv.getMethod().getReturnType();
        if (actual.equals(original)) return;
        Variable tmp = program.createVariable();
        Variable receiver = inv.getReceiver();
        inv.setReceiver(tmp);
        org.teavm.model.instructions.CastInstruction cast = new org.teavm.model.instructions.CastInstruction();
        cast.setValue(tmp);
        cast.setReceiver(receiver);
        cast.setTargetType(original);
        cast.setWeak(true);
        inv.insertNext(cast);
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

    private static String kind(ValueType t) {
        if (t instanceof ValueType.Primitive) {
            switch (((ValueType.Primitive) t).getKind()) {
                case BOOLEAN: return "Z";
                case BYTE: return "B";
                case SHORT: return "S";
                case CHARACTER: return "C";
                case INTEGER: return "I";
                case LONG: return "J";
                case FLOAT: return "F";
                case DOUBLE: return "D";
                default: return "V";
            }
        }
        if (t == ValueType.VOID) return "V";
        return "L";
    }

    private static ValueType returnType(ValueType t) {
        return kind(t).equals("L") ? ValueType.object("java.lang.Object") : t;
    }

    /**
     * Native methods of third-party classes (LWJGL, JNI bridges...) have no WASM implementation. Give them a body
     * that throws UnsupportedOperationException("native: Cls.method") so the build completes and the first
     * runtime use names the offender. Phase 1/3 replace the ones that matter with real shims.
     */
    private static void stubNative(ClassHolder cls, MethodHolder method) {
        if (!method.hasModifier(org.teavm.model.ElementModifier.NATIVE)) return;
        String n = cls.getName();
        if (n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("jdk.") || n.startsWith("sun.")) return;
        if (method.getAnnotations().get("org.teavm.interop.Import") != null
            || method.getAnnotations().get("org.teavm.jso.JSBody") != null
            || method.getAnnotations().get("org.teavm.jso.JSMethod") != null) return;
        Program p = new Program();
        for (int i = 0; i <= method.parameterCount(); i++) p.createVariable();
        BasicBlock block = p.createBasicBlock();
        Variable e = p.createVariable();
        Variable msg = p.createVariable();
        ConstructInstruction c = new ConstructInstruction();
        c.setType("java.lang.UnsupportedOperationException");
        c.setReceiver(e);
        block.add(c);
        org.teavm.model.instructions.StringConstantInstruction s = new org.teavm.model.instructions.StringConstantInstruction();
        s.setConstant("native: " + n + "." + method.getName());
        s.setReceiver(msg);
        block.add(s);
        InvokeInstruction init = new InvokeInstruction();
        init.setType(InvocationType.SPECIAL);
        init.setMethod(new MethodReference("java.lang.UnsupportedOperationException", "<init>",
            ValueType.object("java.lang.String"), ValueType.VOID));
        init.setInstance(e);
        init.setArguments(msg);
        block.add(init);
        RaiseInstruction raise = new RaiseInstruction();
        raise.setException(e);
        block.add(raise);
        method.getModifiers().remove(org.teavm.model.ElementModifier.NATIVE);
        method.setProgram(p);
    }

    /** Replaces a method body with `throw new UnsupportedOperationException()` or an immediate return (null for objects). */
    private static boolean replaceBody(MethodHolder method, boolean doThrow) {
        boolean returnsNull = !doThrow && (method.getResultType() instanceof ValueType.Object || method.getResultType() instanceof ValueType.Array);
        if (!doThrow && !returnsNull && !method.getResultType().equals(ValueType.VOID)) return false;
        Program p = new Program();
        for (int i = 0; i <= method.parameterCount(); i++) p.createVariable();
        BasicBlock block = p.createBasicBlock();
        if (doThrow) {
            Variable e = p.createVariable();
            ConstructInstruction c = new ConstructInstruction();
            c.setType("java.lang.UnsupportedOperationException");
            c.setReceiver(e);
            block.add(c);
            InvokeInstruction init = new InvokeInstruction();
            init.setType(InvocationType.SPECIAL);
            init.setMethod(new MethodReference("java.lang.UnsupportedOperationException", "<init>", ValueType.VOID));
            init.setInstance(e);
            block.add(init);
            RaiseInstruction raise = new RaiseInstruction();
            raise.setException(e);
            block.add(raise);
        } else if (returnsNull) {
            Variable v = p.createVariable();
            org.teavm.model.instructions.NullConstantInstruction n = new org.teavm.model.instructions.NullConstantInstruction();
            n.setReceiver(v);
            block.add(n);
            ExitInstruction exit = new ExitInstruction();
            exit.setValueToReturn(v);
            block.add(exit);
        } else {
            block.add(new ExitInstruction());
        }
        method.setProgram(p);
        return true;
    }

    /**
     * Constructors that cannot be replaced by a factory because they run as `super(...)` (e.g. a class extending
     * Thread): retarget to a constructor TeaVM has, dropping the arguments it cannot take.
     */
    private static void aliasSuperConstructor(InvokeInstruction inv, MethodReference ref) {
        if (!ref.getClassName().equals("java.lang.Thread")) return;
        List<? extends Variable> args = inv.getArguments();
        // Thread(ThreadGroup, Runnable, String[, long stackSize]) -> Thread(Runnable, String)
        if (args.size() >= 3 && ref.parameterType(0).equals(ValueType.object("java.lang.ThreadGroup"))) {
            Variable runnable = args.get(1);
            Variable name = args.get(2);
            inv.setMethod(new MethodReference("java.lang.Thread", "<init>",
                ValueType.object("java.lang.Runnable"), ValueType.object("java.lang.String"), ValueType.VOID));
            inv.setArguments(runnable, name);
        }
    }
}
