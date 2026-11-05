package java.nio.channels;

public abstract class SelectableChannel implements AutoCloseable {
    protected SelectableChannel() {}
    public abstract void close() throws java.io.IOException;
}
