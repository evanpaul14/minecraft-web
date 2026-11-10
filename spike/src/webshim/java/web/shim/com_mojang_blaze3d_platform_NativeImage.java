package web.shim;

import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;

/**
 * PNG output (screenshots, world icons, texture dumps). Vanilla goes through an STBIWriteCallback, whose interface's static
 * initialiser builds an FFI descriptor with MethodHandles (unavailable here); this encodes the pixels directly instead.
 */
public final class com_mojang_blaze3d_platform_NativeImage {
    private com_mojang_blaze3d_platform_NativeImage() {}

    /**
     * {@code read(byte[])} (downloaded skins): vanilla copies small images into a MemoryStack buffer, whose address the native
     * heap cannot resolve ("memAddress of a non-array buffer"); a NativeHeap block works like {@code read(InputStream)}'s.
     */
    public static NativeImage override_read(byte[] bytes) throws IOException {
        ByteBuffer b = NativeHeap.allocBuffer(bytes.length);
        try {
            b.put(bytes).flip();
            return NativeImage.read(b);
        } finally {
            NativeHeap.freeBuffer(b);
        }
    }

    public static boolean override_writeToChannel(NativeImage self, WritableByteChannel channel) throws IOException {
        int w = self.getWidth(), h = self.getHeight(), comp = self.format().components();
        byte[] png = org_lwjgl_stb_STBImageWrite.encode(NativeHeap.buffer(self.getPointer(), w * h * comp), w, h, comp, w * comp);
        ByteBuffer b = ByteBuffer.wrap(png);
        while (b.hasRemaining()) channel.write(b);
        return true;
    }
}
