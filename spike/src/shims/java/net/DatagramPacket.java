package java.net;

public final class DatagramPacket {
    private byte[] buf; private int length;
    public DatagramPacket(byte[] buf, int length) { this.buf = buf; this.length = length; }
    public DatagramPacket(byte[] buf, int length, InetAddress address, int port) { this.buf = buf; this.length = length; }
    public byte[] getData() { return buf; }
    public int getLength() { return length; }
    public InetAddress getAddress() { return null; }
    public int getPort() { return 0; }
}
