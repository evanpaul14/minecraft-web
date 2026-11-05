package web.shim;

import java.lang.reflect.Type;

/**
 * Guava's TypeCapture reads the generic superclass of an anonymous subclass, which TeaVM cannot reflect. DFU only needs
 * each token to be a distinct, stable identity, so use the anonymous class itself as the captured type.
 */
public final class com_google_common_reflect_TypeCapture {
    private com_google_common_reflect_TypeCapture() {}

    public static Type override_capture(Object self) { return self.getClass(); }
}
