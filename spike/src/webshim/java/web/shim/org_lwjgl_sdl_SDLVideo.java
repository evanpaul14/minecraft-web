package web.shim;

import java.nio.IntBuffer;

/** SDL window calls backed by the browser host. The window handle is always 1; the host owns a single canvas. */
public final class org_lwjgl_sdl_SDLVideo {
    private org_lwjgl_sdl_SDLVideo() {}

    private static final long FLAG_FULLSCREEN = 0x1L;

    /** One display, id 1: the screen the page is on. */
    public static IntBuffer override_SDL_GetDisplays() { return IntBuffer.wrap(new int[] {1}); }

    public static int override_SDL_GetPrimaryDisplay() { return 1; }
    public static int override_SDL_GetDisplayForWindow(long window) { return 1; }
    public static String override_SDL_GetCurrentVideoDriver() { return "web"; }

    public static boolean override_SDL_GetWindowPosition(long window, IntBuffer x, IntBuffer y) {
        if (x != null) x.put(0, WebHost.x());
        if (y != null) y.put(0, WebHost.y());
        return true;
    }

    public static boolean override_SDL_GetWindowSizeInPixels(long window, IntBuffer w, IntBuffer h) {
        if (w != null) w.put(0, WebHost.framebufferWidth());
        if (h != null) h.put(0, WebHost.framebufferHeight());
        return true;
    }

    public static float override_SDL_GetWindowPixelDensity(long window) { return WebHost.pixelDensity(); }
    public static long override_SDL_GetWindowFlags(long window) { return WebHost.isFullscreen() ? FLAG_FULLSCREEN : 0L; }

    public static boolean override_SDL_SetWindowTitle(long window, CharSequence title) {
        WebHost.setTitle(title == null ? "" : title.toString());
        return true;
    }

    public static boolean override_SDL_SetWindowSize(long window, int w, int h) { WebHost.setSize(w, h); return true; }
    public static boolean override_SDL_SetWindowPosition(long window, int x, int y) { WebHost.setPosition(x, y); return true; }
    public static boolean override_SDL_SetWindowMinimumSize(long window, int w, int h) { return true; }
    public static boolean override_SDL_SetWindowMaximumSize(long window, int w, int h) { return true; }
    public static boolean override_SDL_SetWindowFullscreen(long window, boolean fullscreen) { WebHost.setFullscreen(fullscreen); return true; }
    public static boolean override_SDL_SetWindowBordered(long window, boolean bordered) { return true; }
    public static boolean override_SDL_SetWindowMouseGrab(long window, boolean grabbed) { WebHost.setMouseGrab(grabbed); return true; }
    public static boolean override_SDL_SyncWindow(long window) { return true; }
    public static boolean override_SDL_RestoreWindow(long window) { return true; }
    public static void override_SDL_DestroyWindow(long window) {}
}
