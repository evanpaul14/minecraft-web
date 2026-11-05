package java.lang;

public final class RuntimePermission {
    private final String name;
    public RuntimePermission(String name) { this.name = name; }
    public String getName() { return name; }
}
