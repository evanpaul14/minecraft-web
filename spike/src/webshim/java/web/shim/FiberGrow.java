package web.shim;

/**
 * Array growth for org.teavm.runtime.Fiber.push. Fiber's own use of Arrays.copyOf can become a suspension point
 * (copyOf -> exception constructors -> async virtuals), and a suspending copyOf calls Fiber.push to save its frame,
 * which grows the stack through copyOf again: unbounded recursion. Plain allocation plus arraycopy never suspends.
 * Not listed in webshim-classes.txt: RedirectTransformer wires it up by hand.
 */
public final class FiberGrow {
    private FiberGrow() { }

    public static int[] growInt(int[] a, int n) { int[] r = new int[n]; System.arraycopy(a, 0, r, 0, Math.min(a.length, n)); return r; }
    public static long[] growLong(long[] a, int n) { long[] r = new long[n]; System.arraycopy(a, 0, r, 0, Math.min(a.length, n)); return r; }
    public static float[] growFloat(float[] a, int n) { float[] r = new float[n]; System.arraycopy(a, 0, r, 0, Math.min(a.length, n)); return r; }
    public static double[] growDouble(double[] a, int n) { double[] r = new double[n]; System.arraycopy(a, 0, r, 0, Math.min(a.length, n)); return r; }
    public static Object[] growObject(Object[] a, int n) { Object[] r = new Object[n]; System.arraycopy(a, 0, r, 0, Math.min(a.length, n)); return r; }
}
