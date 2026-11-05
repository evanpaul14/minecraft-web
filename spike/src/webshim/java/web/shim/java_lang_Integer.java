package web.shim;

public final class java_lang_Integer {
    private java_lang_Integer() {}

    public static int parseUnsignedInt(String s, int radix) {
        if (s == null) throw new NumberFormatException("Cannot parse null string");
        if (s.startsWith("-")) throw new NumberFormatException("Illegal leading minus sign on unsigned string " + s);
        long v = Long.parseLong(s.startsWith("+") ? s.substring(1) : s, radix);
        if (v > 0xFFFFFFFFL) throw new NumberFormatException("String value " + s + " exceeds range of unsigned int.");
        return (int) v;
    }
}
