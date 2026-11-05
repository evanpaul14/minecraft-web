package web.shim;

import java.io.IOException;
import java.io.Reader;

public final class java_io_Reader {
    private java_io_Reader() {}

    public static String readAllAsString(Reader self) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = self.read(buf, 0, buf.length)) >= 0) sb.append(buf, 0, n);
        return sb.toString();
    }
}
