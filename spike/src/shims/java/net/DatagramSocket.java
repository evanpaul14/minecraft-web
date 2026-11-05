package java.net;

public class DatagramSocket implements AutoCloseable {
    public DatagramSocket() throws SocketException { throw new SocketException("sockets are unavailable on the web"); }
    public void close() {}
}
