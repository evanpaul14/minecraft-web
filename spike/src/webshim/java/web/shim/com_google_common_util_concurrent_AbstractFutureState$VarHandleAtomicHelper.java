package web.shim;

/**
 * Guava picks its atomic helper in a try/catch chain (Unsafe, VarHandle, then synchronized).
 * Failing construction here keeps the VarHandle class graph out of the build; Guava falls back.
 */
public final class com_google_common_util_concurrent_AbstractFutureState$VarHandleAtomicHelper {
    private com_google_common_util_concurrent_AbstractFutureState$VarHandleAtomicHelper() {}

    public static Object override__new() { throw new UnsupportedOperationException("VarHandle is unavailable on the web"); }
}
