package web.probe;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** Reproduces the title-logo load: resource stream, TextureUtil.readResource, NativeImage.read. */
public class PngProbe {
    private static String hex(ByteBuffer b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n && i < b.limit(); i++) sb.append(String.format("%02x", b.get(i)));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        InputStream in = web.shim.Resources.open("assets/minecraft/textures/gui/title/mojangstudios.png");
        System.out.println("stream=" + in);
        ByteBuffer buf = TextureUtil.readResource(in);
        System.out.println("pos=" + buf.position() + " lim=" + buf.limit() + " cap=" + buf.capacity() + " rem=" + buf.remaining() + " first=" + hex(buf, 16));
        byte[] copy = new byte[buf.remaining()];
        buf.duplicate().get(copy);
        System.out.println("copy.length=" + copy.length + " b0=" + (copy.length > 0 ? copy[0] : -1) + " b1=" + (copy.length > 1 ? copy[1] : -1));
        int v = ((copy[0] & 255) << 24) | ((copy[1] & 255) << 16) | ((copy[2] & 255) << 8) | (copy[3] & 255);
        int w = ((copy[4] & 255) << 24) | ((copy[5] & 255) << 16) | ((copy[6] & 255) << 8) | (copy[7] & 255);
        System.out.println("v=" + Integer.toHexString(v) + " lit=" + Integer.toHexString(0x89504E47) + " eq=" + (v == 0x89504E47) + " w=" + Integer.toHexString(w) + " eq2=" + (w == 0x0D0A1A0A));
        try {
            web.shim.PngDecoder d = web.shim.PngDecoder.decode(copy);
            System.out.println("direct decode " + d.width + "x" + d.height + " c=" + d.channels);
        } catch (Throwable t) { System.out.println("direct threw " + t); }
        try {
            NativeImage img = NativeImage.read(buf);
            System.out.println("decoded " + img.getWidth() + "x" + img.getHeight());
        } catch (Throwable t) {
            System.out.println("threw " + t);
        }
    }
}
