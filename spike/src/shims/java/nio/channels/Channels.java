package java.nio.channels;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;

public final class Channels {
    private Channels() {}

    public static InputStream newInputStream(FileChannel ch) { throw new UnsupportedOperationException("channels are unavailable on the web"); }
    public static OutputStream newOutputStream(FileChannel ch) { throw new UnsupportedOperationException("channels are unavailable on the web"); }

    public static ReadableByteChannel newChannel(InputStream in) {
        return new ReadableByteChannel() {
            private boolean open = true;
            public int read(ByteBuffer dst) throws IOException {
                if (!dst.hasRemaining()) return 0;
                byte[] buf = new byte[Math.min(dst.remaining(), 8192)];
                int n = in.read(buf, 0, buf.length);
                if (n > 0) dst.put(buf, 0, n);
                return n;
            }
            public boolean isOpen() { return open; }
            public void close() throws IOException { open = false; in.close(); }
        };
    }

    public static WritableByteChannel newChannel(OutputStream out) {
        return new WritableByteChannel() {
            private boolean open = true;
            public int write(ByteBuffer src) throws IOException {
                int n = src.remaining();
                byte[] buf = new byte[n];
                src.get(buf);
                out.write(buf, 0, n);
                return n;
            }
            public boolean isOpen() { return open; }
            public void close() throws IOException { open = false; out.close(); }
        };
    }

    public static Writer newWriter(WritableByteChannel ch, Charset cs) {
        OutputStream os = new OutputStream() {
            public void write(int b) throws IOException { write(new byte[] { (byte) b }, 0, 1); }
            public void write(byte[] b, int off, int len) throws IOException { ch.write(ByteBuffer.wrap(b, off, len)); }
            public void close() throws IOException { ch.close(); }
        };
        return new OutputStreamWriter(os, cs);
    }
}
