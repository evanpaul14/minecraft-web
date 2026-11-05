package java.io;

/** Web shim: Java serialization is unavailable; every read fails. */
public class ObjectInputStream extends InputStream {
    public ObjectInputStream(InputStream in) throws IOException { throw new IOException("Java serialization is unavailable on the web"); }
    protected ObjectInputStream() {}
    public final Object readObject() throws IOException, ClassNotFoundException { throw new IOException("Java serialization is unavailable on the web"); }
    public void defaultReadObject() throws IOException, ClassNotFoundException { throw new IOException("Java serialization is unavailable on the web"); }
    public int read() throws IOException { return -1; }
}
