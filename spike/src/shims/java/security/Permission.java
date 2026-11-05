package java.security;

/** Web shim: permissions are never checked, but types that name one must be real subtypes. */
public abstract class Permission {
    private final String name;
    public Permission(String name) { this.name = name; }
    public final String getName() { return name; }
}
