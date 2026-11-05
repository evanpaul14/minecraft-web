package web.shim;

import java.nio.ByteBuffer;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** ByteBuffer overloads, implemented over the byte[] API (copying). */
public final class java_util_zip_Inflater {
    private java_util_zip_Inflater() {}

    public static void setInput(Inflater self, ByteBuffer input) {
        byte[] b = new byte[input.remaining()];
        input.get(b);
        self.setInput(b);
    }

    public static int inflate(Inflater self, ByteBuffer output) throws DataFormatException {
        byte[] b = new byte[output.remaining()];
        int n = self.inflate(b);
        output.put(b, 0, n);
        return n;
    }
}
