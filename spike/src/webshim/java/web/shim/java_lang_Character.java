package web.shim;

public final class java_lang_Character {
    private java_lang_Character() {}

    public static int codePointOf(String name) { throw new IllegalArgumentException("Unrecognized character name :" + name); }

    public static String toString(int codePoint) {
        if (codePoint < 0 || codePoint > 0x10FFFF) throw new IllegalArgumentException();
        return new StringBuilder().appendCodePoint(codePoint).toString();
    }
}
