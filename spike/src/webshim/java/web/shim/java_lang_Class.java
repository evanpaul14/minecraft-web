package web.shim;

import java.lang.reflect.Type;

public final class java_lang_Class {
    private java_lang_Class() {}

    public static java.io.InputStream override_getResourceAsStream(Class<?> self, String name) { return Resources.open(self, name); }
    public static java.net.URL getResource(Class<?> self, String name) { return null; }
    public static Type getGenericSuperclass(Class<?> self) { return self.getSuperclass(); }
    public static Type[] getGenericInterfaces(Class<?> self) { return self.getInterfaces(); }
    public static Object[] getSigners(Class<?> self) { return null; }
    public static boolean isAnonymousClass(Class<?> self) { return false; }
    public static Module getModule(Class<?> self) { return Module.unnamed(); }
}
