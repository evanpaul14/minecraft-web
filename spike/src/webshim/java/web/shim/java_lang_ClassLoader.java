package web.shim;

import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;

public final class java_lang_ClassLoader {
    private java_lang_ClassLoader() {}

    public static java.io.InputStream override_getResourceAsStream(ClassLoader self, String name) { return Resources.open(name); }
    public static java.io.InputStream override_getSystemResourceAsStream(String name) { return Resources.open(name); }
    public static URL getResource(ClassLoader self, String name) { return null; }
    public static Enumeration<URL> getResources(ClassLoader self, String name) { return Collections.emptyEnumeration(); }
    public static URL getSystemResource(String name) { return null; }
    public static Enumeration<URL> getSystemResources(String name) { return Collections.emptyEnumeration(); }
    public static Class<?> loadClass(ClassLoader self, String name) throws ClassNotFoundException { throw new ClassNotFoundException(name); }
}
