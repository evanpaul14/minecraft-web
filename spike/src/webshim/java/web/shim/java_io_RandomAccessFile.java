package web.shim;

import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;

public final class java_io_RandomAccessFile {
    private java_io_RandomAccessFile() {}
    public static FileChannel getChannel(RandomAccessFile self) { throw new UnsupportedOperationException("FileChannel is unavailable on the web"); }
}
