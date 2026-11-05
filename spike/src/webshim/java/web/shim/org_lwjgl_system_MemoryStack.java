package web.shim;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.lwjgl.system.MemoryStack;

/**
 * LWJGL's MemoryStack carves buffers out of native memory, which does not exist here. The window/input paths only use it
 * for small scratch buffers that are filled and read back in Java, so heap buffers are equivalent. There is no stack
 * object: {@code stackPush} yields null and {@code close} ignores its receiver.
 */
public final class org_lwjgl_system_MemoryStack {
    private org_lwjgl_system_MemoryStack() {}

    public static MemoryStack override_stackPush() { return null; }
    public static void override_close(MemoryStack self) {}
    public static IntBuffer override_mallocInt(MemoryStack self, int size) { return IntBuffer.allocate(size); }
    public static FloatBuffer override_mallocFloat(MemoryStack self, int size) { return FloatBuffer.allocate(size); }
}
