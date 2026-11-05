package web.shim;

import java.io.FileInputStream;
import java.nio.channels.FileChannel;

public final class java_io_FileInputStream {
    private java_io_FileInputStream() {}
    public static FileChannel getChannel(FileInputStream self) { throw new UnsupportedOperationException("FileChannel is unavailable on the web"); }
}
