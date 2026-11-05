package java.io;

/** Web shim: Java serialization is unavailable. */
public class ObjectStreamClass implements Serializable {
    private ObjectStreamClass() {}
    public static ObjectStreamClass lookup(Class<?> cl) { return null; }
    public static ObjectStreamClass lookupAny(Class<?> cl) { return null; }
}
