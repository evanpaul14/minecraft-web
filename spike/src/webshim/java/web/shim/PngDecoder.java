package web.shim;

import java.io.ByteArrayOutputStream;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Minimal PNG reader standing in for stb_image: every colour type and bit depth, tRNS, no interlacing. Output matches
 * stb's channel conventions: grey 1, grey+alpha 2, RGB 3, RGBA 4; palette images are RGB (RGBA with tRNS); a tRNS chunk on
 * grey or RGB adds an alpha channel.
 */
public final class PngDecoder {
    public final int width, height, channels;
    public final byte[] pixels;

    private PngDecoder(int w, int h, int c, byte[] px) { width = w; height = h; channels = c; pixels = px; }

    private static int u32(byte[] b, int o) { return ((b[o] & 255) << 24) | ((b[o + 1] & 255) << 16) | ((b[o + 2] & 255) << 8) | (b[o + 3] & 255); }

    public static PngDecoder decode(byte[] d) {
        if (d.length < 33 || u32(d, 0) != 0x89504E47 || u32(d, 4) != 0x0D0A1A0A) throw new IllegalArgumentException("not a PNG file");
        int w = 0, h = 0, depth = 0, ctype = 0, interlace = 0;
        byte[] palette = null, trns = null;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        int pos = 8;
        while (pos + 8 <= d.length) {
            int len = u32(d, pos);
            String type = new String(d, pos + 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            int data = pos + 8;
            if (len < 0 || data + len > d.length) throw new IllegalArgumentException("truncated PNG chunk " + type);
            switch (type) {
                case "IHDR": w = u32(d, data); h = u32(d, data + 4); depth = d[data + 8] & 255; ctype = d[data + 9] & 255; interlace = d[data + 12] & 255; break;
                case "PLTE": palette = java.util.Arrays.copyOfRange(d, data, data + len); break;
                case "tRNS": trns = java.util.Arrays.copyOfRange(d, data, data + len); break;
                case "IDAT": idat.write(d, data, len); break;
                default:
            }
            pos = data + len + 4;
            if (type.equals("IEND")) break;
        }
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("bad PNG header");
        if (interlace != 0) throw new IllegalArgumentException("interlaced PNG is not supported");
        int samples = ctype == 2 ? 3 : ctype == 4 ? 2 : ctype == 6 ? 4 : 1;
        int bitsPerPixel = samples * depth;
        int stride = (w * bitsPerPixel + 7) / 8;
        int bpp = Math.max(1, bitsPerPixel / 8);

        byte[] raw = new byte[(stride + 1) * h];
        Inflater inf = new Inflater();
        inf.setInput(idat.toByteArray());
        try {
            int off = 0;
            while (off < raw.length) {
                int n = inf.inflate(raw, off, raw.length - off);
                if (n == 0 && (inf.finished() || inf.needsInput() || inf.needsDictionary())) break;
                off += n;
            }
            if (off < raw.length) throw new IllegalArgumentException("PNG image data too short");
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("corrupt PNG data: " + e.getMessage());
        } finally {
            inf.end();
        }

        // Undo the scanline filters in place.
        byte[] cur = new byte[stride], prev = new byte[stride];
        byte[] rows = new byte[stride * h];
        for (int y = 0; y < h; y++) {
            int f = raw[y * (stride + 1)] & 255;
            System.arraycopy(raw, y * (stride + 1) + 1, cur, 0, stride);
            for (int i = 0; i < stride; i++) {
                int a = i >= bpp ? cur[i - bpp] & 255 : 0, b = prev[i] & 255, c = i >= bpp ? prev[i - bpp] & 255 : 0;
                int x = cur[i] & 255;
                switch (f) {
                    case 0: break;
                    case 1: x += a; break;
                    case 2: x += b; break;
                    case 3: x += (a + b) >> 1; break;
                    case 4: {
                        int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
                        x += (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
                        break;
                    }
                    default: throw new IllegalArgumentException("bad PNG filter " + f);
                }
                cur[i] = (byte) x;
            }
            System.arraycopy(cur, 0, rows, y * stride, stride);
            byte[] t = prev; prev = cur; cur = t;
        }

        boolean hasTrns = trns != null;
        int outCh = ctype == 3 ? (hasTrns ? 4 : 3) : ctype == 0 ? (hasTrns ? 2 : 1) : ctype == 2 ? (hasTrns ? 4 : 3) : samples;
        byte[] out = new byte[w * h * outCh];
        int maxVal = (1 << depth) - 1;
        for (int y = 0; y < h; y++) {
            int rowBase = y * stride;
            for (int x = 0; x < w; x++) {
                int o = (y * w + x) * outCh;
                if (ctype == 3) {
                    int idx = sample(rows, rowBase, x, depth);
                    out[o] = palette[idx * 3]; out[o + 1] = palette[idx * 3 + 1]; out[o + 2] = palette[idx * 3 + 2];
                    if (outCh == 4) out[o + 3] = (byte) (trns != null && idx < trns.length ? trns[idx] : 255);
                } else if (ctype == 0) {
                    int v = sample(rows, rowBase, x, depth);
                    out[o] = scale(v, depth, maxVal);
                    if (outCh == 2) out[o + 1] = (byte) (trns.length >= 2 && v == (((trns[0] & 255) << 8) | (trns[1] & 255)) ? 0 : 255);
                } else if (depth == 8) {
                    for (int c = 0; c < samples; c++) out[o + c] = rows[rowBase + x * samples + c];
                    if (ctype == 2 && outCh == 4) {
                        boolean key = trns.length >= 6 && (out[o] & 255) == (trns[1] & 255) && (out[o + 1] & 255) == (trns[3] & 255) && (out[o + 2] & 255) == (trns[5] & 255);
                        out[o + 3] = (byte) (key ? 0 : 255);
                    }
                } else { // 16-bit: keep the high byte, as stb's 8-bit loader does
                    for (int c = 0; c < samples; c++) out[o + c] = rows[rowBase + (x * samples + c) * 2];
                    if (ctype == 2 && outCh == 4) out[o + 3] = (byte) 255;
                }
            }
        }
        return new PngDecoder(w, h, outCh, out);
    }

    private static int sample(byte[] rows, int rowBase, int x, int depth) {
        if (depth == 8) return rows[rowBase + x] & 255;
        if (depth == 16) return ((rows[rowBase + x * 2] & 255) << 8) | (rows[rowBase + x * 2 + 1] & 255);
        int bit = x * depth;
        int b = rows[rowBase + (bit >> 3)] & 255;
        return (b >> (8 - depth - (bit & 7))) & ((1 << depth) - 1);
    }

    private static byte scale(int v, int depth, int maxVal) {
        if (depth == 8) return (byte) v;
        if (depth == 16) return (byte) (v >> 8);
        return (byte) (v * 255 / maxVal);
    }

    /** stb's channel conversion for a requested component count (0 keeps the file's). */
    byte[] convert(int desired) {
        if (desired == 0 || desired == channels) return pixels;
        int n = width * height;
        byte[] out = new byte[n * desired];
        for (int i = 0; i < n; i++) {
            int s = i * channels, o = i * desired;
            int r, g, b, a;
            switch (channels) {
                case 1: r = g = b = pixels[s] & 255; a = 255; break;
                case 2: r = g = b = pixels[s] & 255; a = pixels[s + 1] & 255; break;
                case 3: r = pixels[s] & 255; g = pixels[s + 1] & 255; b = pixels[s + 2] & 255; a = 255; break;
                default: r = pixels[s] & 255; g = pixels[s + 1] & 255; b = pixels[s + 2] & 255; a = pixels[s + 3] & 255;
            }
            switch (desired) {
                case 1: out[o] = (byte) ((r * 77 + g * 150 + b * 29) >> 8); break;
                case 2: out[o] = (byte) ((r * 77 + g * 150 + b * 29) >> 8); out[o + 1] = (byte) a; break;
                case 3: out[o] = (byte) r; out[o + 1] = (byte) g; out[o + 2] = (byte) b; break;
                default: out[o] = (byte) r; out[o + 1] = (byte) g; out[o + 2] = (byte) b; out[o + 3] = (byte) a;
            }
        }
        return out;
    }
}
