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
}
