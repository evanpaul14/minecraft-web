package web.shim;

public final class java_lang_Math {
    private java_lang_Math() {}

    /** Not fused (two roundings); good enough for rendering math. */
    public static float fma(float a, float b, float c) { return (float) ((double) a * (double) b + (double) c); }

    public static double fma(double a, double b, double c) { return a * b + c; }

    public static int powExact(int x, int n) {
        if (n < 0) throw new ArithmeticException("negative exponent");
        int r = 1;
        for (int i = 0; i < n; i++) r = Math.multiplyExact(r, x);
        return r;
    }
}
