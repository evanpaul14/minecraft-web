package java.net;

public class InetSocketAddress extends SocketAddress {
    private final String host;
    private final int port;
    private final InetAddress addr;

    public InetSocketAddress(int port) { this((String) null, port); }
    public InetSocketAddress(String hostname, int port) {
        if (port < 0 || port > 0xFFFF) throw new IllegalArgumentException("port out of range:" + port);
        this.host = hostname;
        this.port = port;
        this.addr = null;
    }
    public InetSocketAddress(InetAddress addr, int port) {
        this.host = null;
        this.port = port;
        this.addr = addr;
    }

    public static InetSocketAddress createUnresolved(String host, int port) { return new InetSocketAddress(host, port); }

    public final int getPort() { return port; }
    public final InetAddress getAddress() { return addr; }
    public final String getHostName() { return host != null ? host : addr != null ? addr.getHostName() : "0.0.0.0"; }
    public final String getHostString() { return getHostName(); }
    public final boolean isUnresolved() { return addr == null; }
    public String toString() { return getHostName() + ":" + port; }
    public final boolean equals(Object o) {
        return o instanceof InetSocketAddress s && s.port == port && getHostName().equals(s.getHostName());
    }
    public final int hashCode() { return getHostName().hashCode() + port; }
}
