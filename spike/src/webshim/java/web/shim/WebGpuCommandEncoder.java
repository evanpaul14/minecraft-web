package web.shim;

import org.teavm.jso.typedarrays.Int8Array;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;
import org.joml.Vector4fc;

/**
 * Eager, CPU-side encoder: buffer and texture copies and clears execute immediately on the {@link WebGpuBuffer} /
 * {@link WebGpuTexture} byte arrays. Phase 3 replaces this with a GPUCommandEncoder; the CPU copies stay as the mirror source.
 */
final class WebGpuCommandEncoder implements CommandEncoderBackend {
    private final WebGpuTransientMemory transientMemory = new WebGpuTransientMemory();

    @Override public void submit() {}
    @Override public TransientMemory transientMemory() { return transientMemory; }

    @Override public RenderPassBackend createRenderPass(RenderPassDescriptor d) {
        StringBuilder j = new StringBuilder("{\"label\":").append(WebGpuRenderPipeline.q(d.label() == null ? "pass" : d.label().get())).append(",\"colors\":[");
        int w = 0, h = 0;
        boolean live = true, firstColor = true;
        for (var a : d.colorAttachments()) {
            if (a.textureView() == null) continue;
            WebGpuTexture t = tex(a.textureView().texture());
            int mip = a.textureView().baseMipLevel();
            int id = t.sync();
            if (id < 0) { live = false; continue; }
            if (w == 0) { w = t.getWidth(mip); h = t.getHeight(mip); }
            if (!firstColor) j.append(',');
            firstColor = false;
            j.append("{\"tex\":").append(id).append(",\"mip\":").append(mip).append(",\"clear\":");
            Optional<Vector4fc> clear = a.clearValue();
            if (clear.isPresent()) { Vector4fc c = clear.get(); j.append('[').append(c.x()).append(',').append(c.y()).append(',').append(c.z()).append(',').append(c.w()).append(']'); }
            else j.append("null");
            j.append('}');
        }
        j.append("],\"depth\":");
        var depth = d.depthAttachment();
        if (depth != null && depth.textureView() != null) {
            WebGpuTexture t = tex(depth.textureView().texture());
            int mip = depth.textureView().baseMipLevel();
            int id = t.sync();
            if (id < 0) live = false;
            if (w == 0) { w = t.getWidth(mip); h = t.getHeight(mip); }
            OptionalDouble v = depth.clearValue();
            j.append("{\"tex\":").append(id).append(",\"mip\":").append(mip).append(",\"clear\":").append(v.isPresent() ? Double.toString(v.getAsDouble()) : "null").append('}');
        } else j.append("null");
        var area = d.renderArea();
        j.append(",\"w\":").append(w).append(",\"h\":").append(h).append(",\"area\":");
        if (area != null) j.append('[').append(area.x()).append(',').append(area.y()).append(',').append(area.width()).append(',').append(area.height()).append(']');
        else j.append("null");
        j.append('}');
        if (live && w > 0) WebHost.passBegin(j.toString());
        else live = false;
        return new WebGpuRenderPass(live);
    }

    @Override public void submitRenderPass() { if (WebGpuRenderPass.current != null) { WebGpuRenderPass.current.end(); } }

    private static WebGpuTexture tex(GpuTexture t) { return (WebGpuTexture) t; }
    private static WebGpuBuffer buf(GpuBuffer b) { return (WebGpuBuffer) b; }

    @Override public void clearColorTexture(GpuTexture t, Vector4fc c) { clearColor(tex(t), c, 0, 0, 0, -1, -1); }

    @Override public void clearColorAndDepthTextures(GpuTexture color, Vector4fc c, GpuTexture depth, double d) {
        clearColor(tex(color), c, 0, 0, 0, -1, -1);
        clearDepth(tex(depth), d, 0, 0, 0, -1, -1);
    }

    @Override public void clearColorAndDepthTextures(GpuTexture color, Vector4fc c, GpuTexture depth, double d, int x, int y, int w, int h, int mip) {
        clearColor(tex(color), c, mip, x, y, w, h);
        clearDepth(tex(depth), d, mip, x, y, w, h);
    }

    @Override public void clearDepthTexture(GpuTexture depth, double d) { clearDepth(tex(depth), d, 0, 0, 0, -1, -1); }

    /** Fills a region (w/h of -1 means the whole mip) of every layer. Only 8-bit UNORM and 32-bit float colors are modelled. */
    private static void clearColor(WebGpuTexture t, Vector4fc c, int mip, int x0, int y0, int w, int h) {
        if (t.gpuOwned()) {
            int id = t.sync();
            if (id >= 0) WebHost.texClear(id, mip, c.x(), c.y(), c.z(), c.w(), false, 0, x0, y0, w, h);
            return;
        }
        GpuFormat f = t.getFormat();
        int n = f.componentCount();
        float[] comp = {c.x(), c.y(), c.z(), c.w()};
        byte[] px = new byte[f.blockSize()];
        switch (f.componentType()) {
            case UNORM_8 -> { for (int i = 0; i < n; i++) px[i] = (byte) Math.round(Math.max(0f, Math.min(1f, comp[i])) * 255f); }
            case FLOAT_32 -> {
                ByteBuffer bb = ByteBuffer.wrap(px).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                for (int i = 0; i < n; i++) bb.putFloat(comp[i]);
            }
            default -> { /* other formats clear to zero */ }
        }
        fill(t, px, mip, x0, y0, w, h);
    }

    private static void clearDepth(WebGpuTexture t, double d, int mip, int x0, int y0, int w, int h) {
        if (t.gpuOwned()) {
            int id = t.sync();
            if (id >= 0) WebHost.texClear(id, mip, 0, 0, 0, 0, true, d, x0, y0, w, h);
            return;
        }
        GpuFormat f = t.getFormat();
        byte[] px = new byte[f.blockSize()];
        if (f == GpuFormat.D32_FLOAT) {
            ByteBuffer.wrap(px).order(java.nio.ByteOrder.LITTLE_ENDIAN).putFloat((float) d);
        } else if (f == GpuFormat.D16_UNORM) {
            int v = (int) Math.round(Math.max(0, Math.min(1, d)) * 65535.0);
            px[0] = (byte) v;
            px[1] = (byte) (v >> 8);
        } else {
            return; // packed depth/stencil formats: not modelled yet
        }
        fill(t, px, mip, x0, y0, w, h);
    }

    private static void fill(WebGpuTexture t, byte[] px, int mip, int x0, int y0, int w, int h) {
        int tw = t.getWidth(mip), th = t.getHeight(mip);
        int rw = w < 0 ? tw - x0 : Math.min(w, tw - x0);
        int rh = h < 0 ? th - y0 : Math.min(h, th - y0);
        byte[] data = t.bytes(mip);
        int bpp = px.length;
        for (int layer = 0; layer < t.getDepthOrLayers(); layer++) {
            for (int y = y0; y < y0 + rh; y++) {
                int o = t.offset(mip, layer, x0, y);
                for (int x = 0; x < rw; x++, o += bpp) System.arraycopy(px, 0, data, o, bpp);
            }
            t.uploadRegion(mip, layer, x0, y0, rw, rh);
        }
    }

    @Override public void writeToBuffer(GpuBufferSlice slice, ByteBuffer data) {
        if (buf(slice.buffer()).gpuOnly()) {
            byte[] tmp = new byte[data.remaining()];
            data.duplicate().get(tmp);
            int id = buf(slice.buffer()).sync();
            if (id >= 0) WebHost.bufWrite(id, (int) slice.offset(), Int8Array.copyFromJavaArray(tmp));
            return;
        }
        ByteBuffer dst = buf(slice.buffer()).bytes().duplicate();
        dst.position((int) slice.offset());
        ByteBuffer src = data.duplicate();
        int n = src.remaining();
        dst.put(src);
        buf(slice.buffer()).markDirty(slice.offset(), n);
    }

    @Override public void copyToBuffer(GpuBufferSlice src, GpuBufferSlice dst) {
        if (buf(dst.buffer()).gpuOnly()) {
            // Into a GPU-resident buffer: a GPU copy, queued after the source's pending upload (sync), so later CPU writes
            // to the source (the staging buffer is reused every frame) are uploaded after it runs.
            int s = buf(src.buffer()).sync(), d = buf(dst.buffer()).sync();
            if (s >= 0 && d >= 0) WebHost.bufCopy(s, (int) src.offset(), d, (int) dst.offset(), (int) src.length());
            return;
        }
        ByteBuffer s = buf(src.buffer()).bytes().duplicate();
        s.position((int) src.offset()).limit((int) (src.offset() + src.length()));
        ByteBuffer d = buf(dst.buffer()).bytes().duplicate();
        d.position((int) dst.offset());
        d.put(s);
        buf(dst.buffer()).markDirty(dst.offset(), src.length());
    }

    @Override public void writeToTexture(GpuTexture dest, ByteBuffer src, int mip, int layer, int dx, int dy, int w, int h) {
        WebGpuTexture t = tex(dest);
        int bpp = t.bytesPerPixel();
        ByteBuffer s = src.duplicate();
        int base = s.position();
        if (t.gpuOwned()) {
            byte[] tmp = new byte[w * h * bpp];
            s.get(tmp);
            int id = t.sync();
            if (id >= 0) WebHost.texUploadRegion(id, mip, layer, dx, dy, w, h, w * bpp, org.teavm.jso.typedarrays.Int8Array.copyFromJavaArray(tmp));
            return;
        }
        byte[] data = t.bytes(mip);
        for (int y = 0; y < h; y++) {
            s.position(base + y * w * bpp);
            s.get(data, t.offset(mip, layer, dx, dy + y), w * bpp);
        }
        t.uploadRegion(mip, layer, dx, dy, w, h);
    }

    @Override public void copyBufferToTexture(GpuBufferSlice src, int sx, int sy, int sw, int sh, GpuTexture dest, int dx, int dy,
                                              int w, int h, int mip, int layer) {
        WebGpuTexture t = tex(dest);
        int bpp = t.bytesPerPixel();
        ByteBuffer s = buf(src.buffer()).bytes().duplicate();
        long base = src.offset() + ((long) sy * sw + sx) * bpp;
        if (t.gpuOwned()) {
            byte[] tmp = new byte[w * h * bpp];
            for (int y = 0; y < h; y++) { s.position((int) (base + (long) y * sw * bpp)); s.get(tmp, y * w * bpp, w * bpp); }
            int id = t.sync();
            if (id >= 0) WebHost.texUploadRegion(id, mip, layer, dx, dy, w, h, w * bpp, org.teavm.jso.typedarrays.Int8Array.copyFromJavaArray(tmp));
            return;
        }
        byte[] data = t.bytes(mip);
        for (int y = 0; y < h; y++) {
            s.position((int) (base + (long) y * sw * bpp));
            s.get(data, t.offset(mip, layer, dx, dy + y), w * bpp);
        }
        t.uploadRegion(mip, layer, dx, dy, w, h);
    }

    @Override public void copyTextureToBuffer(GpuTexture src, GpuBuffer dst, long offset, Runnable done, int mip) {
        copyTextureToBuffer(src, dst, offset, done, mip, 0, 0, src.getWidth(mip), src.getHeight(mip));
    }

    @Override public void copyTextureToBuffer(GpuTexture src, GpuBuffer dst, long offset, Runnable done, int mip, int x, int y, int w, int h) {
        WebGpuTexture t = tex(src);
        int bpp = t.bytesPerPixel();
        if (t.gpuOwned()) {
            // Render targets exist only on the GPU: read back asynchronously; `done` runs on a later frame (pollReadbacks).
            int id = t.sync();
            int ticket = id >= 0 ? WebHost.texReadback(id, mip, x, y, w, h, bpp) : -1;
            if (ticket < 0) { if (done != null) done.run(); return; }
            READBACKS.add(new Readback(ticket, buf(dst), (int) offset, done));
            return;
        }
        ByteBuffer d = buf(dst).bytes().duplicate();
        d.position((int) offset);
        byte[] data = t.bytes(mip);
        for (int row = 0; row < h; row++) d.put(data, t.offset(mip, 0, x, y + row), w * bpp);
        if (done != null) done.run();
    }

    private record Readback(int ticket, WebGpuBuffer dst, int offset, Runnable done) {}
    private static final java.util.ArrayList<Readback> READBACKS = new java.util.ArrayList<>();

    /** Once per presented frame: copies finished GPU readbacks into their buffers and runs the callbacks, in issue order. */
    static void pollReadbacks() {
        while (!READBACKS.isEmpty()) {
            Readback r = READBACKS.get(0);
            int state = WebHost.readbackState(r.ticket());
            if (state == 0) return; // still in flight
            READBACKS.remove(0);
            if (state > 0) {
                byte[] bytes = WebHost.readbackTake(r.ticket()).copyToJavaArray();
                ByteBuffer d = r.dst().bytes().duplicate();
                d.position(r.offset());
                d.put(bytes, 0, Math.min(bytes.length, d.remaining()));
                r.dst().markDirty(r.offset(), bytes.length);
            } else {
                WebHost.readbackTake(r.ticket());
                System.out.println("[gpu] texture readback failed");
            }
            if (r.done() != null) r.done().run();
        }
    }

    @Override public void copyTextureToTexture(GpuTexture src, GpuTexture dst, int mip, int dx, int dy, int sx, int sy, int w, int h) {
        WebGpuTexture s = tex(src), d = tex(dst);
        if (s.gpuOwned() || d.gpuOwned()) {
            int si = s.sync(), di = d.sync();
            if (si >= 0 && di >= 0) WebHost.texCopy(si, di, mip, sx, sy, dx, dy, w, h);
            return;
        }
        int bpp = s.bytesPerPixel();
        for (int row = 0; row < h; row++) {
            System.arraycopy(s.bytes(mip), s.offset(mip, 0, sx, sy + row), d.bytes(mip), d.offset(mip, 0, dx, dy + row), w * bpp);
        }
        d.uploadRegion(mip, 0, dx, dy, w, h);
    }

    @Override public GpuFence createFence() {
        return new GpuFence() {
            @Override public void close() {}
            @Override public boolean awaitCompletion(long timeoutNanos) { return true; }
        };
    }

    @Override public void writeTimestamp(GpuQueryPool pool, int index) {}
}
