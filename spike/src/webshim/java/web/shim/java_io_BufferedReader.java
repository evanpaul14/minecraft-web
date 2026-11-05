package web.shim;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Writer;

public final class java_io_BufferedReader {
    private java_io_BufferedReader() {}

    public static long transferTo(BufferedReader self, Writer out) throws IOException {
        char[] buf = new char[8192];
        long total = 0;
        int n;
        while ((n = self.read(buf, 0, buf.length)) >= 0) {
            out.write(buf, 0, n);
            total += n;
        }
        return total;
    }
}
