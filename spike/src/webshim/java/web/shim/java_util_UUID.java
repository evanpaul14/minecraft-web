package web.shim;

import java.util.UUID;

/** TeaVM's UUID only keeps its canonical string, so bits are derived from it. */
public final class java_util_UUID {
    private java_util_UUID() {}

    public static UUID _new(long most, long least) {
        return UUID.fromString(hex(most >>> 32, 8) + "-" + hex(most >>> 16, 4) + "-" + hex(most, 4)
            + "-" + hex(least >>> 48, 4) + "-" + hex(least, 12));
    }

    private static String hex(long v, int digits) {
        String s = Long.toHexString(v & (digits == 16 ? -1L : (1L << (digits * 4)) - 1));
        StringBuilder sb = new StringBuilder();
        for (int i = s.length(); i < digits; i++) sb.append('0');
        return sb.append(s).toString();
    }

    public static long getMostSignificantBits(UUID self) {
        String[] p = self.toString().split("-");
        return (Long.parseLong(p[0], 16) << 32) | (Long.parseLong(p[1], 16) << 16) | Long.parseLong(p[2], 16);
    }

    public static long getLeastSignificantBits(UUID self) {
        String[] p = self.toString().split("-");
        return (Long.parseLong(p[3], 16) << 48) | Long.parseLong(p[4], 16);
    }
}
