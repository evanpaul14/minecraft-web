package web.shim;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import org.lwjgl.stb.STBIWriteCallbackI;

/** stb_image_write for PNG only (screenshots, texture dumps): filter none, fast deflate. */
public final class org_lwjgl_stb_STBImageWrite {
    private org_lwjgl_stb_STBImageWrite() {}

    public static int override_nstbi_write_png_to_func(long func, long context, int w, int h, int comp, long data, int stride) {
        Object cb = org_lwjgl_system_Upcalls.lookup(func);
        if (!(cb instanceof STBIWriteCallbackI callback) || w <= 0 || h <= 0 || comp < 1 || comp > 4) return 0;
        if (stride == 0) stride = w * comp;
        ByteBuffer src = NativeHeap.buffer(data, stride * (h - 1) + w * comp);
        byte[] png = encode(src, w, h, comp, stride);
        long addr = NativeHeap.alloc(png.length);
        try {
            NativeHeap.buffer(addr, png.length).put(png);
            callback.invoke(context, addr, png.length);
        } finally {
            NativeHeap.free(addr);
        }
        return 1;
    }

    static byte[] encode(ByteBuffer src, int w, int h, int comp, int stride) {
        int rowLen = w * comp + 1;
        byte[] raw = new byte[rowLen * h];
        for (int y = 0; y < h; y++) {
            raw[y * rowLen] = 0; // filter: none
            src.position(y * stride);
            src.get(raw, y * rowLen + 1, w * comp);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length + 128);
        put(out, new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
        byte[] ihdr = new byte[13];
        putInt(ihdr, 0, w); putInt(ihdr, 4, h);
        ihdr[8] = 8;
        ihdr[9] = (byte) switch (comp) { case 1 -> 0; case 2 -> 4; case 3 -> 2; default -> 6; };
        chunk(out, "IHDR", ihdr);
        chunk(out, "IDAT", zlib(raw));
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /** Fast deflate (screenshots are a few MB raw); stored blocks if the deflater fails. */
    private static byte[] zlib(byte[] raw) {
        try {
            java.util.zip.Deflater d = new java.util.zip.Deflater(java.util.zip.Deflater.BEST_SPEED);
            d.setInput(raw);
            d.finish();
            ByteArrayOutputStream o = new ByteArrayOutputStream(raw.length / 4 + 64);
            byte[] buf = new byte[65536];
            while (!d.finished()) {
                int n = d.deflate(buf);
                if (n == 0 && d.needsInput()) break;
                o.write(buf, 0, n);
            }
            d.end();
            return o.toByteArray();
        } catch (Throwable t) {
            return zlibStored(raw);
        }
    }

    private static byte[] zlibStored(byte[] raw) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(raw.length + raw.length / 65535 * 5 + 16);
        o.write(0x78); o.write(0x01);
        int pos = 0;
        do {
            int n = Math.min(65535, raw.length - pos);
            o.write(pos + n >= raw.length ? 1 : 0);
            o.write(n); o.write(n >> 8); o.write(~n); o.write(~n >> 8);
            o.write(raw, pos, n);
            pos += n;
        } while (pos < raw.length);
        int a = 1, b = 0;
        for (byte x : raw) { a = (a + (x & 255)) % 65521; b = (b + a) % 65521; }
        int ad = (b << 16) | a;
        o.write(ad >>> 24); o.write(ad >>> 16); o.write(ad >>> 8); o.write(ad);
        return o.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] body) {
        byte[] len = new byte[4]; putInt(len, 0, body.length);
        put(out, len);
        byte[] t = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        put(out, t); put(out, body);
        int crc = ~0;
        for (byte[] part : new byte[][] {t, body}) for (byte x : part) {
            crc ^= x & 255;
            for (int k = 0; k < 8; k++) crc = (crc >>> 1) ^ (0xEDB88320 & -(crc & 1));
        }
        byte[] c = new byte[4]; putInt(c, 0, ~crc);
        put(out, c);
    }

    private static void put(ByteArrayOutputStream o, byte[] b) { o.write(b, 0, b.length); }

    private static void putInt(byte[] b, int o, int v) { b[o] = (byte) (v >>> 24); b[o + 1] = (byte) (v >>> 16); b[o + 2] = (byte) (v >>> 8); b[o + 3] = (byte) v; }
}
