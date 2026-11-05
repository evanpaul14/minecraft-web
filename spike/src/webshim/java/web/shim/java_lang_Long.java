package web.shim;

import java.math.BigInteger;

public final class java_lang_Long {
    private java_lang_Long() {}

    public static long parseUnsignedLong(String s, int radix) {
        if (s == null) throw new NumberFormatException("Cannot parse null string");
        if (s.startsWith("-")) throw new NumberFormatException("Illegal leading minus sign on unsigned string " + s);
        BigInteger v = new BigInteger(s.startsWith("+") ? s.substring(1) : s, radix);
        if (v.bitLength() > 64) throw new NumberFormatException("String value " + s + " exceeds range of unsigned long.");
        return v.longValue();
    }
}
