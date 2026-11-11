/*
 *  Copyright 2015 Alexey Andreev.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.teavm.model.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.teavm.callgraph.CallGraph;
import org.teavm.callgraph.CallGraphNode;
import org.teavm.callgraph.CallSite;
import org.teavm.dependency.DependencyInfo;
import org.teavm.interop.Async;
import org.teavm.model.ClassReader;
import org.teavm.model.ElementModifier;
import org.teavm.model.ListableClassReaderSource;
import org.teavm.model.MethodDescriptor;
import org.teavm.model.MethodReader;
import org.teavm.model.MethodReference;
import org.teavm.model.ProgramReader;
import org.teavm.model.VariableReader;
import org.teavm.model.instructions.AbstractInstructionReader;
import org.teavm.runtime.Fiber;

public class AsyncMethodFinder {
    private Set<MethodReference> asyncMethods = new HashSet<>();
    private DependencyInfo dependency;
    private Map<MethodReference, Boolean> asyncFamilyMethods = new HashMap<>();
    private Set<MethodReference> readonlyAsyncMethods = Collections.unmodifiableSet(asyncMethods);
    private Set<MethodReference> readonlyAsyncFamilyMethods = Collections.unmodifiableSet(asyncFamilyMethods.keySet());
    private CallGraph callGraph;
    private ListableClassReaderSource classSource;
    private boolean hasAsyncMethods;

    public AsyncMethodFinder(CallGraph callGraph, DependencyInfo dependency) {
        this.callGraph = callGraph;
        this.dependency = dependency;
    }

    public Set<MethodReference> getAsyncMethods() {
        return readonlyAsyncMethods;
    }

    public Set<MethodReference> getAsyncFamilyMethods() {
        return readonlyAsyncFamilyMethods;
    }

    // mcweb diagnostics: MCWEB_ASYNC_REPORT=<file> writes every async root (method with a monitor or @Async) and, for each
    // method whose name contains one of the comma-separated MCWEB_ASYNC_WHY substrings, the call chain that made it async.
    private static final String REPORT = System.getenv("MCWEB_ASYNC_REPORT");
    private static final String[] WHY = System.getenv("MCWEB_ASYNC_WHY") == null ? new String[0]
            : System.getenv("MCWEB_ASYNC_WHY").split(",");
    private final StringBuilder report = new StringBuilder();

    // mcweb: "sync class initializers". Every static method of a class with a <clinit> calls it (an init check), so a class
    // whose initializer can reach any suspension point in the (imprecise) call graph made all its static methods async, and
    // with them most of the game (Mth.lerp via Mth.<clinit> -> Util.make -> ... -> Thread.sleep): ~30% of the worker's CPU
    // went to Fiber bookkeeping. With the system property mcweb.clinitSync set (to a deny-list file, one class per line),
    // initializers of game and library classes (not java.*, javax.*, jdk.*, sun.*, org.teavm.*, web.*) not on the list do
    // not make their callers async (library ones too: Throwable.fillInStackTrace reached netty's DefaultPromise.<clinit>,
    // which made every exception constructor async, String.format ICU's). Such an initializer must never actually suspend: web.shim.ClinitGuard (injected by the build plugin) throws if one tries.
    private static final java.util.Set<String> CLINIT_DENY = readClinitDeny();
    private int clinitCuts;
    private final Set<MethodReference> clinitCutSet = new HashSet<>();

    private static java.util.Set<String> readClinitDeny() {
        String path = System.getProperty("mcweb.clinitSync");
        if (path == null) {
            return null;
        }
        java.util.Set<String> deny = new HashSet<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(path))) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("#")) {
                    deny.add(line);
                }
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

    // Sync methods besides class initializers: Throwable's constructors, every fillInStackTrace() and toString() override, and
    // Formatter.format (see RedirectTransformer.isSyncMethod, which guards them; keep the two in step). Through the imprecise
    // call graph they made every method that can throw or build an error message async (Holder.value, PalettedContainer.get).
    private static boolean isSyncMethod(MethodReference ref) {
        if (CLINIT_DENY == null || CLINIT_DENY.contains(ref.getClassName() + "." + ref.getName())) {
            return false;
        }
        String name = ref.getName();
        return (ref.getClassName().equals("java.lang.Throwable") && name.equals("<init>"))
                || (name.equals("fillInStackTrace") && ref.parameterCount() == 0
                && ref.getReturnType().isObject("java.lang.Throwable"))
                || (name.equals("toString") && ref.parameterCount() == 0 && ref.getReturnType().isObject(String.class))
                || (ref.getClassName().equals("java.util.Formatter") && name.equals("format"));
    }

    public static boolean isSyncClinitClass(String className) {
        return CLINIT_DENY != null && !isRuntimeClass(className)
                && !CLINIT_DENY.contains(className);
    }

    private void reportRoot(MethodReference method, String kind) {
        if (REPORT != null) {
            report.append("ROOT ").append(kind).append(' ').append(method).append('\n');
        }
    }

    // Kept out of add(): add() recurses once per caller level, so its frame size bounds the call-chain depth (StackOverflowError).
    private void reportWhy(MethodReference methodRef, CallStack stack) {
        if (REPORT == null) {
            return;
        }
        String name = methodRef.toString();
        for (String w : WHY) {
            if (!w.isEmpty() && name.contains(w)) {
                report.append("WHY ").append(methodRef).append(stack).append('\n');
                return;
            }
        }
    }

    public void find(ListableClassReaderSource classSource) {
        this.classSource = classSource;
        // mcweb JSPI mode (system property mcweb.jspi, set by build.gradle.kts unless -Pcoroutines): blocking calls suspend the real wasm
        // stack (WebAssembly.Suspending / promising, see org.teavm.runtime.Fiber), so no method needs the coroutine
        // transformation: the async set stays empty.
        if (System.getProperty("mcweb.jspi") != null) {
            System.err.println("[mcweb] JSPI mode: 0 async methods (no coroutine transformation)");
            return;
        }
        hasAsyncMethods = findAsyncMethods();
        for (String clsName : classSource.getClassNames()) {
            ClassReader cls = classSource.get(clsName);
            for (MethodReader method : cls.getMethods()) {
                if (!dependency.getReachableMethods().contains(method.getReference())
                        || asyncMethods.contains(method.getReference())) {
                    continue;
                }
                if (method.getAnnotations().get(Async.class.getName()) != null) {
                    reportRoot(method.getReference(), "@Async");
                    add(method.getReference(), new CallStack(method.getReference(), null));
                }
            }
        }
        if (hasAsyncMethods) {
            for (String clsName : classSource.getClassNames()) {
                ClassReader cls = classSource.get(clsName);
                for (MethodReader method : cls.getMethods()) {
                    if (!dependency.getReachableMethods().contains(method.getReference())
                            || asyncMethods.contains(method.getReference()) || method.getProgram() == null) {
                        continue;
                    }
                    if (hasMonitor(method)) {
                        reportRoot(method.getReference(), "monitor");
                        add(method.getReference(), new CallStack(method.getReference(), null));
                    }
                }
            }
        }
        for (MethodReference method : asyncMethods) {
            addOverriddenToFamily(method);
        }
        for (String clsName : classSource.getClassNames()) {
            ClassReader cls = classSource.get(clsName);
            for (MethodReader method : cls.getMethods()) {
                addToFamily(method.getReference());
            }
        }
        for (Map.Entry<MethodReference, Boolean> entry : new ArrayList<>(asyncFamilyMethods.entrySet())) {
            if (!entry.getValue()) {
                asyncFamilyMethods.remove(entry.getKey());
            }
        }
        if (CLINIT_DENY != null) {
            System.err.println("[mcweb] sync class initializers: " + clinitCuts + " async initializers no longer propagate; "
                    + asyncMethods.size() + " async methods");
        }
        if (REPORT != null) {
            report.append("TOTAL async ").append(asyncMethods.size()).append(", async family ")
                    .append(asyncFamilyMethods.size()).append('\n');
            try {
                java.nio.file.Files.writeString(java.nio.file.Path.of(REPORT), report);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }
    }

    private boolean findAsyncMethods() {
        boolean result = false;
        loop: for (String clsName : classSource.getClassNames()) {
            ClassReader cls = classSource.get(clsName);
            for (MethodReader method : cls.getMethods()) {
                if (!asyncMethods.contains(method.getReference()) || method.getProgram() == null) {
                    continue;
                }
                if (hasMonitor(method)) {
                    result = true;
                    break loop;
                }
            }
        }
        boolean hasThreads = dependency.getReachableMethods().contains(new MethodReference(
                Thread.class, "start", void.class));
        return result && hasThreads;
    }

    public boolean hasAsyncMethods() {
        return hasAsyncMethods;
    }

    private boolean hasMonitor(MethodReader method) {
        if (method.hasModifier(ElementModifier.SYNCHRONIZED)) {
            return true;
        }
        ProgramReader program = method.getProgram();
        AsyncInstructionReader insnReader = new AsyncInstructionReader();
        for (int i = 0; i < program.basicBlockCount(); ++i) {
            program.basicBlockAt(i).readAllInstructions(insnReader);
            if (insnReader.async) {
                return true;
            }
        }
        return false;
    }

    private void add(MethodReference methodRef, CallStack stack) {
        if (methodRef.getClassName().equals(Fiber.class.getName())) {
            return;
        }

        // A sync initializer must stay out of asyncMethods: in it, its body would get suspend/resume code and every
        // InitClass of it a split point, while the callers (cut here) stay sync. That mismatch underflowed the fiber
        // stack at boot (Fiber.popInt -> aiiobe recursion, run clinit1).
        if ((methodRef.getName().equals("<clinit>") && isSyncClinitClass(methodRef.getClassName()))
                || isSyncMethod(methodRef)) {
            if (clinitCutSet.add(methodRef)) {
                clinitCuts++;
            }
            return;
        }
        if (!asyncMethods.add(methodRef)) {
            return;
        }
        if (WHY.length > 0) {
            reportWhy(methodRef, stack);
        }
        CallGraphNode node = callGraph.getNode(methodRef);
        if (node == null) {
            return;
        }
        ClassReader cls = classSource.get(methodRef.getClassName());
        if (cls == null) {
            return;
        }
        MethodReader method = cls.getMethod(methodRef.getDescriptor());
        if (method == null) {
            return;
        }

        if (!hasAsyncMethods && methodRef.getClassName().equals("java.lang.Object")
                && (methodRef.getName().equals("monitorEnter") || methodRef.getName().equals("monitorExit"))
                && methodRef.parameterCount() == 1) {
            return;
        }
        for (CallSite callSite : node.getCallerCallSites()) {
            for (CallGraphNode caller : callSite.getCallers()) {
                add(caller.getMethod(), new CallStack(caller.getMethod(), stack));
            }
        }
    }

    static class CallStack {
        MethodReference method;
        CallStack next;

        CallStack(MethodReference method, CallStack next) {
            this.method = method;
            this.next = next;
        }

        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            CallStack stack = this;
            while (stack != null) {
                sb.append("\n    calling " + stack.method);
                stack = stack.next;
            }
            return sb.toString();
        }
    }

    private void addOverriddenToFamily(MethodReference methodRef) {
        asyncFamilyMethods.put(methodRef, true);
        ClassReader cls = classSource.get(methodRef.getClassName());
        if (cls == null) {
            return;
        }
        for (MethodReference overriddenMethod : findOverriddenMethods(cls, methodRef.getDescriptor())) {
            addOverriddenToFamily(overriddenMethod);
        }
    }

    private boolean addToFamily(MethodReference methodRef) {
        Boolean cachedResult = asyncFamilyMethods.get(methodRef);
        if (cachedResult != null) {
            return cachedResult;
        }
        boolean result = addToFamilyCacheMiss(methodRef);
        asyncFamilyMethods.put(methodRef, result);
        return result;
    }

    private boolean addToFamilyCacheMiss(MethodReference methodRef) {
        if (asyncMethods.contains(methodRef)) {
            return true;
        }
        ClassReader cls = classSource.get(methodRef.getClassName());
        if (cls == null) {
            return false;
        }
        for (MethodReference overriddenMethod : findOverriddenMethods(cls, methodRef.getDescriptor())) {
            if (addToFamily(overriddenMethod)) {
                return true;
            }
        }
        return false;
    }

    private Set<MethodReference> findOverriddenMethods(ClassReader cls, MethodDescriptor methodDesc) {
        List<String> parents = new ArrayList<>();
        if (cls.getParent() != null) {
            parents.add(cls.getParent());
        }
        parents.addAll(cls.getInterfaces());

        Set<String> visited = new HashSet<>();
        Set<MethodReference> overridden = new HashSet<>();
        for (String parent : parents) {
            findOverriddenMethods(parent, methodDesc, overridden, visited);
        }
        return overridden;
    }

    private void findOverriddenMethods(String className, MethodDescriptor methodDesc, Set<MethodReference> result,
            Set<String> visited) {
        if (!visited.add(className)) {
            return;
        }
        if (methodDesc.getName().equals("<init>") || methodDesc.getName().equals("<clinit>")) {
            return;
        }
        ClassReader cls = classSource.get(className);
        if (cls == null) {
            return;
        }
        MethodReader method = cls.getMethod(methodDesc);
        if (method != null) {
            if (!method.hasModifier(ElementModifier.STATIC) && !method.hasModifier(ElementModifier.FINAL)) {
                result.add(method.getReference());
            }
        } else {
            if (cls.getParent() != null) {
                findOverriddenMethods(cls.getParent(), methodDesc, result, visited);
            }
            for (String iface : cls.getInterfaces()) {
                findOverriddenMethods(iface, methodDesc, result, visited);
            }
        }
    }

    static class AsyncInstructionReader extends AbstractInstructionReader {
        boolean async;

        @Override
        public void monitorEnter(VariableReader objectRef) {
            async = true;
        }
    }
}
