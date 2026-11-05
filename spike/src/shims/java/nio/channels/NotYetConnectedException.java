package java.nio.channels;

public class NotYetConnectedException extends IllegalStateException {
    public NotYetConnectedException() {}
    public NotYetConnectedException(String msg) { super(msg); }
}
