package java.net;

public final class Inet6Address extends InetAddress {
    Inet6Address(String host, byte[] addr) { super(host, addr); }
    public static Inet6Address getByAddress(String host, byte[] addr, NetworkInterface nif) throws UnknownHostException { return new Inet6Address(host, addr); }
    public static Inet6Address getByAddress(String host, byte[] addr, int scopeId) throws UnknownHostException { return new Inet6Address(host, addr); }
}
