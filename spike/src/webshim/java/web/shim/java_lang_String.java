package web.shim;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public final class java_lang_String {
    private java_lang_String() {}

    /** Deprecated String(byte[] ascii, int hibyte, int offset, int count). */
    public static String _new(byte[] ascii, int hibyte, int offset, int count) {
        char[] c = new char[count];
        for (int i = 0; i < count; i++) c[i] = (char) (((hibyte & 0xff) << 8) | (ascii[offset + i] & 0xff));
        return new String(c);
    }

    public static Stream<String> lines(String self) {
        List<String> out = new ArrayList<>();
        int start = 0, n = self.length();
        for (int i = 0; i < n; i++) {
            char c = self.charAt(i);
            if (c == '\n' || c == '\r') {
                out.add(self.substring(start, i));
                if (c == '\r' && i + 1 < n && self.charAt(i + 1) == '\n') i++;
                start = i + 1;
            }
        }
        if (start < n) out.add(self.substring(start));
        return out.stream();
    }
}
