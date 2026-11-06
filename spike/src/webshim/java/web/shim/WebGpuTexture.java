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
    @Override public void close() { closed = true; }
}
