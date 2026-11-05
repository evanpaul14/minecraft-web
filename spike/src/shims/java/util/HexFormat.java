package java.util;

/** Web shim for java.util.HexFormat (the parts the game and its libraries use). */
public final class HexFormat {
    private static final HexFormat HEX = new HexFormat("", "", "", false);
    private static final char[] LOWER = "0123456789abcdef".toCharArray();
    private static final char[] UPPER = "0123456789ABCDEF".toCharArray();

    private final String delimiter, prefix, suffix;
    private final boolean upper;

    private HexFormat(String delimiter, String prefix, String suffix, boolean upper) {
        this.delimiter = delimiter;
        this.prefix = prefix;
        this.suffix = suffix;
        this.upper = upper;
    }

    public static HexFormat of() { return HEX; }
    public static HexFormat ofDelimiter(String delimiter) { return new HexFormat(Objects.requireNonNull(delimiter), "", "", false); }
    public HexFormat withDelimiter(String d) { return new HexFormat(Objects.requireNonNull(d), prefix, suffix, upper); }
    public HexFormat withPrefix(String p) { return new HexFormat(delimiter, Objects.requireNonNull(p), suffix, upper); }
    public HexFormat withSuffix(String s) { return new HexFormat(delimiter, prefix, Objects.requireNonNull(s), upper); }
    public HexFormat withUpperCase() { return new HexFormat(delimiter, prefix, suffix, true); }
    public HexFormat withLowerCase() { return new HexFormat(delimiter, prefix, suffix, false); }
    public String delimiter() { return delimiter; }
    public String prefix() { return prefix; }
    public String suffix() { return suffix; }
    public boolean isUpperCase() { return upper; }

    public String formatHex(byte[] bytes) { return formatHex(bytes, 0, bytes.length); }

    public String formatHex(byte[] bytes, int from, int to) {
        Objects.checkFromToIndex(from, to, bytes.length);
        StringBuilder sb = new StringBuilder();
        char[] digits = upper ? UPPER : LOWER;
        for (int i = from; i < to; i++) {
            if (i > from) sb.append(delimiter);
            sb.append(prefix).append(digits[(bytes[i] >> 4) & 0xF]).append(digits[bytes[i] & 0xF]).append(suffix);
        }
        return sb.toString();
    }

    public byte[] parseHex(CharSequence s) { return parseHex(s, 0, s.length()); }

    public byte[] parseHex(CharSequence s, int from, int to) {
        Objects.checkFromToIndex(from, to, s.length());
        int stride = prefix.length() + 2 + suffix.length();
        int len = to - from;
        if (len == 0) return new byte[0];
        if ((len + delimiter.length()) % (stride + delimiter.length()) != 0) throw new IllegalArgumentException("extra or missing delimiters or values consisting of prefix, two hexadecimal digits, and suffix");
        int n = (len + delimiter.length()) / (stride + delimiter.length());
        byte[] out = new byte[n];
        int pos = from;
        for (int i = 0; i < n; i++) {
            if (i > 0) pos += delimiter.length();
            pos += prefix.length();
            out[i] = (byte) ((fromHexDigit(s.charAt(pos)) << 4) | fromHexDigit(s.charAt(pos + 1)));
            pos += 2 + suffix.length();
        }
        return out;
    }

    public char toLowHexDigit(int value) { return (upper ? UPPER : LOWER)[value & 0xF]; }
    public char toHighHexDigit(int value) { return (upper ? UPPER : LOWER)[(value >> 4) & 0xF]; }

    public String toHexDigits(byte value) { return toHexDigits(value & 0xFFL, 2); }
    public String toHexDigits(char value) { return toHexDigits(value, 4); }
    public String toHexDigits(short value) { return toHexDigits(value & 0xFFFFL, 4); }
    public String toHexDigits(int value) { return toHexDigits(value & 0xFFFFFFFFL, 8); }
    public String toHexDigits(long value) { return toHexDigits(value, 16); }

    public String toHexDigits(long value, int digits) {
        if (digits < 0 || digits > 16) throw new IllegalArgumentException("number of digits: " + digits);
        char[] table = upper ? UPPER : LOWER;
        char[] out = new char[digits];
        for (int i = digits - 1; i >= 0; i--) {
            out[i] = table[(int) (value & 0xF)];
            value >>>= 4;
        }
        return new String(out);
    }

    public static boolean isHexDigit(int ch) { return fromHexDigitOrNeg(ch) >= 0; }

    public static int fromHexDigit(int ch) {
        int v = fromHexDigitOrNeg(ch);
        if (v < 0) throw new NumberFormatException("not a hexadecimal digit: \"" + (char) ch + "\" = " + ch);
        return v;
    }

    private static int fromHexDigitOrNeg(int ch) {
        if (ch >= '0' && ch <= '9') return ch - '0';
        if (ch >= 'a' && ch <= 'f') return ch - 'a' + 10;
        if (ch >= 'A' && ch <= 'F') return ch - 'A' + 10;
        return -1;
    }

    public static int fromHexDigits(CharSequence s) { return fromHexDigits(s, 0, s.length()); }

    public static int fromHexDigits(CharSequence s, int from, int to) {
        Objects.checkFromToIndex(from, to, s.length());
        if (to - from > 8) throw new IllegalArgumentException("string length greater than 8: " + (to - from));
        int v = 0;
        for (int i = from; i < to; i++) v = (v << 4) | fromHexDigit(s.charAt(i));
        return v;
    }

    public static long fromHexDigitsToLong(CharSequence s) { return fromHexDigitsToLong(s, 0, s.length()); }

    public static long fromHexDigitsToLong(CharSequence s, int from, int to) {
        Objects.checkFromToIndex(from, to, s.length());
        if (to - from > 16) throw new IllegalArgumentException("string length greater than 16: " + (to - from));
        long v = 0;
        for (int i = from; i < to; i++) v = (v << 4) | fromHexDigit(s.charAt(i));
        return v;
    }

    public String toString() {
        return "uppercase: " + upper + ", delimiter: \"" + delimiter + "\", prefix: \"" + prefix + "\", suffix: \"" + suffix + "\"";
    }
}
