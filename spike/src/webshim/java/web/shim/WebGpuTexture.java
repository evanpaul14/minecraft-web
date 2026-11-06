package web.shim;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;

/**
 * CPU-resident texture: one byte array per mip level, array layers / depth slices stored back to back inside a level.
 * Phase 3 mirrors this to a GPUTexture; until then copies and clears run on these arrays.
 */
public final class WebGpuTexture implements GpuTexture {
    private final String label;
    private final int usage;
    private final GpuFormat format;
    private final int width, height, layers, mips;
    private final byte[][] data;
    private boolean closed;
    private int gpuId = -2;          // -2 not created yet, -1 not mirrorable, >= 0 host handle

    WebGpuTexture(String label, int usage, GpuFormat format, int width, int height, int layers, int mips) {
        this.label = label;
        this.usage = usage;
        this.format = format;
        this.width = width;
        this.height = height;
        this.layers = layers;
        this.mips = mips;
        this.data = new byte[mips][];
        for (int m = 0; m < mips; m++) data[m] = new byte[getWidth(m) * getHeight(m) * layers * format.blockSize()];
    }

    public byte[] bytes(int mip) { return data[mip]; }
    /** Render targets live on the GPU only: the CPU bytes are neither written nor uploaded for them. */
    public boolean gpuOwned() { return (usage & GpuTexture.USAGE_RENDER_ATTACHMENT) != 0; }

    /** Pushes a region of the CPU bytes (just modified) to the GPU copy, if one exists; otherwise creation uploads everything. */
    public void uploadRegion(int mip, int layer, int x, int y, int w, int h) {
        if (gpuId < 0 || gpuOwned() || w <= 0 || h <= 0) return;
        int bpp = format.blockSize();
        byte[] tmp = new byte[w * h * bpp];
        for (int row = 0; row < h; row++) System.arraycopy(data[mip], offset(mip, layer, x, y + row), tmp, row * w * bpp, w * bpp);
        WebHost.texUploadRegion(gpuId, mip, layer, x, y, w, h, w * bpp, org.teavm.jso.typedarrays.Int8Array.copyFromJavaArray(tmp));
    }

    public int gpuId() { return gpuId; }

    /** WebGPU format name for the formats that have an exact equivalent (the RGB* formats do not), or null. */
    static String gpuFormat(GpuFormat f) {
        return switch (f.name()) {
            case "RGBA8_UNORM" -> "rgba8unorm";
            case "R8_UNORM" -> "r8unorm";
            case "RG8_UNORM" -> "rg8unorm";
            case "RGBA16_FLOAT" -> "rgba16float";
            case "RGBA32_FLOAT" -> "rgba32float";
            case "R32_FLOAT" -> "r32float";
            case "D32_FLOAT" -> "depth32float";
            case "D16_UNORM" -> "depth16unorm";
            default -> null;
        };
    }

    /** Creates the GPUTexture on first use (uploading the CPU bytes). Returns the host handle, or -1. */
    public int sync() {
        if (closed) return -1;
        if (gpuId == -2) {
            String f = gpuFormat(format);
            gpuId = f == null ? -1 : WebHost.texCreate(f, width, height, layers, mips, label);
            if (gpuId >= 0 && !gpuOwned()) {
                for (int m = 0; m < mips; m++) {
                    WebHost.texUpload(gpuId, m, getWidth(m), getHeight(m), layers, getWidth(m) * format.blockSize(), org.teavm.jso.typedarrays.Int8Array.copyFromJavaArray(data[m]));
                }
            }
        }
        return gpuId;
    }

    public int bytesPerPixel() { return format.blockSize(); }
    /** Byte offset of texel (x, y) in the given layer of the given mip. */
    public int offset(int mip, int layer, int x, int y) {
        return ((layer * getHeight(mip) + y) * getWidth(mip) + x) * format.blockSize();
    }

    @Override public int getWidth(int mip) { return Math.max(1, width >> mip); }
    @Override public int getHeight(int mip) { return Math.max(1, height >> mip); }
    @Override public int getDepthOrLayers() { return layers; }
    @Override public int getMipLevels() { return mips; }
    @Override public GpuFormat getFormat() { return format; }
    @Override public int usage() { return usage; }
    @Override public String getLabel() { return label; }
    @Override public boolean isClosed() { return closed; }
    @Override public void close() {
        if (!closed && gpuId >= 0) WebHost.texDestroy(gpuId);
        closed = true;
    }
}
