package java.nio.channels;

/** Type only: the NIO transport is not used on the web. */
public abstract class Selector implements AutoCloseable {
    protected Selector() {}
    public abstract void close() throws java.io.IOException;
}
