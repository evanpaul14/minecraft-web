package java.io;

public class ObjectStreamField implements Comparable<Object> {
    private final String name;
    private final Class<?> type;
    private final boolean unshared;

    public ObjectStreamField(String name, Class<?> type) { this(name, type, false); }
    public ObjectStreamField(String name, Class<?> type, boolean unshared) {
        if (name == null) throw new NullPointerException();
        this.name = name;
        this.type = type;
        this.unshared = unshared;
    }

    public String getName() { return name; }
    public Class<?> getType() { return type; }
    public boolean isUnshared() { return unshared; }
    public int compareTo(Object o) { return name.compareTo(((ObjectStreamField) o).name); }
}
