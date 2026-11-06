package web.shim;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;

/**
 * Placeholder pipeline: records the create info and does no GPU work. Real GLSL to WGSL translation and
 * GPURenderPipeline creation replace this; until then render passes drop their draws anyway.
 */
public final class WebGpuRenderPipeline implements BackendRenderPipeline {
    public final CreateInfo info;
    private boolean closed;

    public WebGpuRenderPipeline(CreateInfo info) { this.info = info; }

    @Override public boolean isClosed() { return closed; }
    @Override public void close() { closed = true; }
}
