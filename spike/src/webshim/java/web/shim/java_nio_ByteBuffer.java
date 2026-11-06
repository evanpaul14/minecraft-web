package web.shim;

import java.nio.ByteBuffer;

public final class java_nio_ByteBuffer {
    private java_nio_ByteBuffer() {}

    public static ByteBuffer slice(ByteBuffer self, int index, int length) {
        ByteBuffer d = self.duplicate();
        d.limit(index + length);
        d.position(index);
        return d.slice();
    }

    // TeaVM's absolute 8-byte accessors move the buffer position (the 1/2/4-byte ones do not). Restore it.
    public static long override_getLong(ByteBuffer self, int index) {
        int p = self.position(); self.position(index);
        try { return self.getLong(); } finally { self.position(p); }
    }

    public static double override_getDouble(ByteBuffer self, int index) {
        int p = self.position(); self.position(index);
        try { return self.getDouble(); } finally { self.position(p); }
    }

    public static ByteBuffer override_putLong(ByteBuffer self, int index, long value) {
        int p = self.position(); self.position(index);
        try { self.putLong(value); } finally { self.position(p); }
        return self;
    }

    public static ByteBuffer override_putDouble(ByteBuffer self, int index, double value) {
        int p = self.position(); self.position(index);
        try { self.putDouble(value); } finally { self.position(p); }
        return self;
    }
}
