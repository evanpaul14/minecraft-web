package java.net;

public class Proxy {
    public enum Type { DIRECT, HTTP, SOCKS }

    public static final Proxy NO_PROXY = new Proxy();

    private final Type type;
    private final SocketAddress sa;

    private Proxy() { type = Type.DIRECT; sa = null; }
    public Proxy(Type type, SocketAddress sa) { this.type = type; this.sa = sa; }

    public Type type() { return type; }
    public SocketAddress address() { return sa; }
    public String toString() { return type == Type.DIRECT ? "DIRECT" : type + " @ " + sa; }
    public final boolean equals(Object o) {
        return o instanceof Proxy p && p.type == type && java.util.Objects.equals(p.sa, sa);
    }
    public final int hashCode() { return type.hashCode() + (sa == null ? 0 : sa.hashCode()); }
}
