package web.shim;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/** stb_image is native. PNG is the only format the game feeds it (textures, resource packs); decoding is {@link PngDecoder}. */
public final class org_lwjgl_stb_STBImage {
    private org_lwjgl_stb_STBImage() {}

    private static String failure = "no error";

    public static ByteBuffer override_stbi_load_from_memory(ByteBuffer buffer, IntBuffer x, IntBuffer y, IntBuffer channelsInFile, int desired) {
        byte[] data = null;
        try {
            ByteBuffer src = buffer.duplicate();
            data = new byte[src.remaining()];
            src.get(data);
            PngDecoder png = PngDecoder.decode(data);
            byte[] px = png.convert(desired);
            x.put(x.position(), png.width);
            y.put(y.position(), png.height);
            channelsInFile.put(channelsInFile.position(), png.channels);
            ByteBuffer out = NativeHeap.allocBuffer(px.length);
            out.put(px);
            out.flip();
            return out;
        } catch (RuntimeException e) {
            failure = (e.getMessage() == null ? e.toString() : e.getMessage())
                + (data == null ? "" : " [len=" + data.length + " first=" + (data.length > 0 ? Integer.toHexString(data[0] & 255) : "-") + (data.length > 3 ? Integer.toHexString(data[3] & 255) : "") + " pos=" + buffer.position() + " lim=" + buffer.limit() + " cap=" + buffer.capacity() + "]");
            return null;
        }
    }

    public static String override_stbi_failure_reason() { return failure; }

    public static void override_nstbi_image_free(long address) { NativeHeap.free(address); }
}
