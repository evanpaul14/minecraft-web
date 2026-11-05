package java.nio.channels;

public class AlreadyConnectedException extends IllegalStateException {
    public AlreadyConnectedException() {}
    public AlreadyConnectedException(String msg) { super(msg); }
}
