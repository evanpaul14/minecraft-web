package web.shim.access;

import com.mojang.blaze3d.platform.Window;

/**
 * Bridges to private {@code Window} members (see RedirectTransformer.rewriteAccessCalls). The bodies never run: calls
 * are rewritten at build time into invocations of the real private methods.
 */
public final class com_mojang_blaze3d_platform_Window {
    private com_mojang_blaze3d_platform_Window() {}

    public static native void onResize(Window self, int w, int h);
    public static native void onFramebufferResize(Window self, int w, int h);
    public static native void onMove(Window self, int x, int y);
    public static native void onFocus(Window self, boolean focused);
    public static native void onIconified(Window self, boolean iconified);
    public static native void onQuitRequested(Window self);
    public static native void requestClose(Window self);
    public static native void updateFullscreenState(Window self);
}
