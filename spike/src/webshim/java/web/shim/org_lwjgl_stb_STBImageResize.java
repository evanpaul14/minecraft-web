package web.shim;

import java.nio.ByteBuffer;

/** stb_image_resize2 stand-in: box-filter average when shrinking, bilinear when enlarging; interleaved 8-bit channels. */
public final class org_lwjgl_stb_STBImageResize {
    private org_lwjgl_stb_STBImageResize() {}

    /** pixelLayout is the channel count (STBIR_1CHANNEL..STBIR_RGBA). Returns the output address, or 0 on failure. */
    public static long override_nstbir_resize_uint8_linear(long in, int iw, int ih, int istride, long out, int ow, int oh, int ostride, int layout) {
        int ch = layout;
        if (ch < 1 || ch > 4 || iw <= 0 || ih <= 0 || ow <= 0 || oh <= 0 || out == 0) return 0;
        if (istride == 0) istride = iw * ch;
        if (ostride == 0) ostride = ow * ch;
        ByteBuffer src = NativeHeap.buffer(in, istride * (ih - 1) + iw * ch);
        ByteBuffer dst = NativeHeap.buffer(out, ostride * (oh - 1) + ow * ch);
        double sx = (double) iw / ow, sy = (double) ih / oh;
        for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) for (int c = 0; c < ch; c++) {
            double v;
            if (sx >= 1 || sy >= 1) {
                double x0 = x * sx, x1 = (x + 1) * sx, y0 = y * sy, y1 = (y + 1) * sy, sum = 0, wsum = 0;
                for (int yy = (int) y0; yy < Math.min(ih, Math.ceil(y1)); yy++) {
                    double wy = Math.min(y1, yy + 1) - Math.max(y0, yy);
                    for (int xx = (int) x0; xx < Math.min(iw, Math.ceil(x1)); xx++) {
                        double w = wy * (Math.min(x1, xx + 1) - Math.max(x0, xx));
                        sum += w * (src.get(yy * istride + xx * ch + c) & 255); wsum += w;
                    }
                }
                v = wsum > 0 ? sum / wsum : 0;
            } else {
                double fx = Math.max(0, Math.min(iw - 1, (x + 0.5) * sx - 0.5)), fy = Math.max(0, Math.min(ih - 1, (y + 0.5) * sy - 0.5));
                int xa = (int) fx, ya = (int) fy, xb = Math.min(iw - 1, xa + 1), yb = Math.min(ih - 1, ya + 1);
                double tx = fx - xa, ty = fy - ya;
                double top = (src.get(ya * istride + xa * ch + c) & 255) * (1 - tx) + (src.get(ya * istride + xb * ch + c) & 255) * tx;
                double bot = (src.get(yb * istride + xa * ch + c) & 255) * (1 - tx) + (src.get(yb * istride + xb * ch + c) & 255) * tx;
                v = top * (1 - ty) + bot * ty;
            }
            dst.put(y * ostride + x * ch + c, (byte) Math.max(0, Math.min(255, (int) Math.round(v))));
        }
        return out;
    }
}
