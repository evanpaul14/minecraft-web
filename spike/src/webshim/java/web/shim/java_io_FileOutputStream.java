package web.shim;

import java.io.FileOutputStream;
import java.nio.channels.FileChannel;

public final class java_io_FileOutputStream {
    private java_io_FileOutputStream() {}
    public static FileChannel getChannel(FileOutputStream self) { throw new UnsupportedOperationException("FileChannel is unavailable on the web"); }
}
