package java.nio.channels;

public class ConnectionPendingException extends IllegalStateException {
    public ConnectionPendingException() {}
    public ConnectionPendingException(String msg) { super(msg); }
}
