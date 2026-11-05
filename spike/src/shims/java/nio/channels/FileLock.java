package java.nio.channels;

import java.io.IOException;

public abstract class FileLock implements AutoCloseable {
    public abstract boolean isValid();
    public abstract void release() throws IOException;
    public final void close() throws IOException { release(); }
}
