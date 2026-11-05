package web.shim;

/**
 * Targets for calls on APIs the web build cannot offer (see RedirectTransformer.KILL_OWNERS).
 * One method per return kind so the rewritten call keeps the type its consumer expects.
 */
public final class Unsupported {
    private Unsupported() {}

    private static UnsupportedOperationException fail(Object self) {
        return new UnsupportedOperationException("not available on the web: " + (self == null ? "null" : self.getClass().getName()));
    }

    public static void killV(Object self) { throw fail(self); }
    public static boolean killZ(Object self) { throw fail(self); }
    public static byte killB(Object self) { throw fail(self); }
    public static short killS(Object self) { throw fail(self); }
    public static char killC(Object self) { throw fail(self); }
    public static int killI(Object self) { throw fail(self); }
    public static long killJ(Object self) { throw fail(self); }
    public static float killF(Object self) { throw fail(self); }
    public static double killD(Object self) { throw fail(self); }
    public static Object killL(Object self) { throw fail(self); }

    private static UnsupportedOperationException failStatic() { return new UnsupportedOperationException("not available on the web"); }

    public static void killStaticV() { throw failStatic(); }
    public static boolean killStaticZ() { throw failStatic(); }
    public static byte killStaticB() { throw failStatic(); }
    public static short killStaticS() { throw failStatic(); }
    public static char killStaticC() { throw failStatic(); }
    public static int killStaticI() { throw failStatic(); }
    public static long killStaticJ() { throw failStatic(); }
    public static float killStaticF() { throw failStatic(); }
    public static double killStaticD() { throw failStatic(); }
    public static Object killStaticL() { throw failStatic(); }
}
