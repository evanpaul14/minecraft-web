package java.nio.channels;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class Channels {
    private Channels() {}
    public static InputStream newInputStream(FileChannel ch) { throw new UnsupportedOperationException("channels are unavailable on the web"); }
    public static OutputStream newOutputStream(FileChannel ch) { throw new UnsupportedOperationException("channels are unavailable on the web"); }
}
