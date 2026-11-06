package web.shim;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

public final class WebGpuTextureView implements GpuTextureView {
    private final WebGpuTexture texture;
    private final int baseMip, mips;
    private boolean closed;

    WebGpuTextureView(WebGpuTexture texture, int baseMip, int mips) {
        this.texture = texture;
        this.baseMip = baseMip;
        this.mips = mips;
    }

    @Override public boolean isClosed() { return closed || texture.isClosed(); }
    @Override public GpuTexture texture() { return texture; }
    @Override public int baseMipLevel() { return baseMip; }
    @Override public int mipLevels() { return mips; }
    @Override public int getWidth(int mip) { return texture.getWidth(baseMip + mip); }
    @Override public int getHeight(int mip) { return texture.getHeight(baseMip + mip); }
    @Override public void close() { closed = true; }
}
