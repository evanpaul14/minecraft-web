package web.shim;

import net.minecraft.util.TimeSource;

/** Backend bootstrap without SDL: the browser needs no init, only a monotonic nanosecond clock. */
public final class com_mojang_blaze3d_systems_RenderSystem {
    private com_mojang_blaze3d_systems_RenderSystem() {}

    public static TimeSource.NanoTimeSource override_initBackendSystem() {
        return () -> (long) WebHost.nowNs();
    }
}
