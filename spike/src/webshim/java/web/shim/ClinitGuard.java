package web.shim;

/**
 * Runtime check for "sync class initializers" (see the mcweb patch to TeaVM's AsyncMethodFinder and RedirectTransformer):
 * initializers of most game and library classes (not java.*, org.teavm.*, web.*) no longer make their callers async, which is only correct if
 * they never suspend. The build plugin injects {@link #enter}/{@link #exit} into those initializers and {@link #check} into
 * Fiber.suspend, so a suspension inside one fails loudly, naming the class (add it to spike/clinit-sync-deny.txt), instead
 * of silently corrupting the fiber's stack. No static initializer of its own: it runs inside Fiber.suspend.
 */
public final class ClinitGuard {
    private ClinitGuard() {}

    private static String[] stack;
    private static int depth;

    public static void enter(String className) {
        if (stack == null) stack = new String[64];
        if (depth < stack.length) stack[depth] = className;
        depth++;
    }

    public static void exit() {
        if (depth > 0) depth--;
    }

    public static void check() {
        if (depth == 0) return;
        String cls = depth <= stack.length ? stack[depth - 1] : "?";
        depth = 0;
        // Report and fail from JS: this runs inside Fiber.suspend, where Java string building, printing and exception
        // constructors (async methods) recursed until the stack overflowed before anything was printed (run clinit2).
        fail(cls);
    }

    @org.teavm.jso.JSBody(params = "cls", script = "var m = '[mcweb] suspension inside sync method or class initializer ' + cls"
        + " + ': add it to spike/clinit-sync-deny.txt and rebuild'; console.error(m); throw new Error(m);")
    private static native void fail(String cls);
}
