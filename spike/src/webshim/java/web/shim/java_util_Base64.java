package web.shim;

import java.util.Base64;

public final class java_util_Base64 {
    private java_util_Base64() {}
    /** Line wrapping/separator ignored (callers here only encode keys). */
    public static Base64.Encoder getMimeEncoder(int lineLength, byte[] lineSeparator) { return Base64.getEncoder(); }
}
