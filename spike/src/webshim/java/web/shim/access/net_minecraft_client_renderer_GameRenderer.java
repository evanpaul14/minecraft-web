package web.shim.access;

import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Path;
import net.minecraft.client.renderer.GameRenderer;

/** Bridges to private {@code GameRenderer} members (see RedirectTransformer.rewriteAccessCalls / rewriteFieldAccess). Never executed. */
public final class net_minecraft_client_renderer_GameRenderer {
    private net_minecraft_client_renderer_GameRenderer() {}

    public static native boolean field_get_hasWorldScreenshot(GameRenderer self);
    public static native void field_set_hasWorldScreenshot(GameRenderer self, boolean value);
    public static native long field_get_lastScreenshotAttempt(GameRenderer self);
    public static native void field_set_lastScreenshotAttempt(GameRenderer self, long value);
    public static native void takeAutoScreenshot(GameRenderer self, Path icon);
    /** Crops the screenshot to a 64x64 square and writes it to the icon file on the IO pool. */
    public static native void static_lambda$takeAutoScreenshot$0(Path icon, NativeImage image);
}
