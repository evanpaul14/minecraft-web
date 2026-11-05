package java.net;

/** Web shim: addresses are opaque strings (the browser resolves names). */
public class InetAddress implements java.io.Serializable {
    private final String host;
    private final byte[] addr;

    protected InetAddress(String host, byte[] addr) { this.host = host; this.addr = addr; }

    public static InetAddress getByName(String host) throws UnknownHostException {
        if (host == null) throw new UnknownHostException("null host");
        return new InetAddress(host, parseLiteral(host));
    }
    public static InetAddress getByAddress(byte[] addr) throws UnknownHostException {
        return new InetAddress(null, addr.clone());
    }
    public static InetAddress getByAddress(String host, byte[] addr) throws UnknownHostException {
        return new InetAddress(host, addr.clone());
    }
    public static InetAddress getLocalHost() throws UnknownHostException { return new InetAddress("localhost", new byte[] { 127, 0, 0, 1 }); }
    public static InetAddress getLoopbackAddress() { return new InetAddress("localhost", new byte[] { 127, 0, 0, 1 }); }

    private static byte[] parseLiteral(String s) {
        String[] p = s.split("\\.");
        if (p.length != 4) return null;
        byte[] b = new byte[4];
        try {
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(p[i]);
                if (v < 0 || v > 255) return null;
                b[i] = (byte) v;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return b;
    }

    public String getHostName() { return host != null ? host : getHostAddress(); }
    public String getCanonicalHostName() { return getHostName(); }
    public byte[] getAddress() { return addr == null ? null : addr.clone(); }

    public String getHostAddress() {
        if (addr == null) return host;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < addr.length; i++) {
            if (i > 0) sb.append('.');
            sb.append(addr[i] & 0xff);
        }
        return sb.toString();
    }

    public boolean isAnyLocalAddress() { return addr != null && addr.length == 4 && addr[0] == 0 && addr[1] == 0 && addr[2] == 0 && addr[3] == 0; }
    public boolean isMulticastAddress() { return addr != null && addr.length == 4 && (addr[0] & 0xf0) == 0xe0; }
    public boolean isLinkLocalAddress() { return addr != null && addr.length == 4 && (addr[0] & 0xff) == 169 && (addr[1] & 0xff) == 254; }
    public boolean isSiteLocalAddress() {
        if (addr == null || addr.length != 4) return false;
        int a = addr[0] & 0xff, b = addr[1] & 0xff;
        return a == 10 || (a == 172 && (b & 0xf0) == 16) || (a == 192 && b == 168);
    }
    public boolean isLoopbackAddress() { return addr != null && addr.length == 4 && addr[0] == 127; }

    public String toString() { return (host != null ? host : "") + "/" + getHostAddress(); }
}
