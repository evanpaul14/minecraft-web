package java.net;

import java.util.Collections;
import java.util.Enumeration;

public final class NetworkInterface {
    private NetworkInterface() {}
    public static Enumeration<NetworkInterface> getNetworkInterfaces() throws SocketException { return Collections.emptyEnumeration(); }
    public static NetworkInterface getByInetAddress(InetAddress addr) throws SocketException { return null; }
    public static NetworkInterface getByName(String name) throws SocketException { return null; }
    public Enumeration<InetAddress> getInetAddresses() { return Collections.emptyEnumeration(); }
    public String getDisplayName() { return "web0"; }
    public String getName() { return "web0"; }
    public boolean isLoopback() throws SocketException { return false; }
    public boolean isVirtual() { return false; }
    public byte[] getHardwareAddress() throws SocketException { return null; }
}
