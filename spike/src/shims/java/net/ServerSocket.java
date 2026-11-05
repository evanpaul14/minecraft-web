package java.net;

public class ServerSocket implements AutoCloseable {
    public ServerSocket() throws java.io.IOException { throw new java.io.IOException("sockets are unavailable on the web"); }
    public ServerSocket(int port) throws java.io.IOException { throw new java.io.IOException("sockets are unavailable on the web"); }
    public int getLocalPort() { return -1; }
    public void close() throws java.io.IOException {}
}
