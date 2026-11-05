package web.shim;

/**
 * Class.forName("java.lang.invoke.VarHandle") succeeds here but the VarHandle helper cannot be built; returning
 * null makes Guava continue with its guarded Unsafe / field-updater / synchronized fallbacks.
 */
public final class com_google_common_util_concurrent_AbstractFutureState$VarHandleAtomicHelperMaker {
    private com_google_common_util_concurrent_AbstractFutureState$VarHandleAtomicHelperMaker() {}

    public static Object override_tryMakeVarHandleAtomicHelper(Object self) { return null; }
}
