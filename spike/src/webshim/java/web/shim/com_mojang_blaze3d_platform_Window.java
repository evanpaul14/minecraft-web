package web.shim;

import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.device.GpuBackend;
import net.minecraft.server.packs.PackMetadataResources;
import com.mojang.blaze3d.platform.IconSet;

/**
 * The window is the page's canvas. Only the members that pass SDL structs (display modes, surfaces, events) or create the
 * native window need replacing here; plain SDLVideo calls are handled in {@link org_lwjgl_sdl_SDLVideo}.
 * Fullscreen is always the browser's (borderless) fullscreen: exclusive display-mode switching does not exist.
 */
public final class com_mojang_blaze3d_platform_Window {
    private com_mojang_blaze3d_platform_Window() {}

    public static String override_getPlatform() { return "Web"; }

    public static long override_createWindow(Window self, GpuBackend backend, int width, int height, String title) {
        WebHost.createWindow(width, height, title);
        return 1L;
    }

    public static VideoMode override_getActiveVideoMode(Window self) {
        return new VideoMode(WebHost.screenWidth(), WebHost.screenHeight(), 8, 8, 8, WebHost.refreshRate());
    }

    public static boolean override_isExclusiveFullscreen(Window self) { return false; }
    public static boolean override_applyExclusiveFullscreen(Window self) { return browserFullscreen(); }
    public static boolean override_applyBorderlessFullscreen(Window self) { return browserFullscreen(); }
    public static boolean override_applyBorderlessFullscreenWindow(Window self) { return browserFullscreen(); }

    /** False when the browser cannot be asked (no user activation): vanilla setMode then keeps the windowed state. */
    private static boolean browserFullscreen() {
        return WebHost.setFullscreen(true);
    }

    /** Page icons come from the HTML, not the game's resource pack. */
    public static void override_setIcon(Window self, PackMetadataResources resources, IconSet icons) {}
}
