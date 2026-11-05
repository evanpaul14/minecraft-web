package web.shim;

import java.nio.FloatBuffer;

/** Mouse state and cursor from the browser host. Cursor handles are 1 + the SDL system-cursor id; 0 is the default. */
public final class org_lwjgl_sdl_SDLMouse {
    private org_lwjgl_sdl_SDLMouse() {}

    public static void override_SDL_WarpMouseInWindow(long window, float x, float y) { WebHost.warpMouse(x, y); }
    public static boolean override_SDL_SetWindowRelativeMouseMode(long window, boolean enabled) {
        WebHost.setRelativeMouse(enabled);
        return true;
    }

    public static int override_SDL_GetMouseState(FloatBuffer x, FloatBuffer y) {
        if (x != null) x.put(0, WebHost.mouseX());
        if (y != null) y.put(0, WebHost.mouseY());
        return 0;
    }

    /** Pages cannot see the pointer outside the viewport, so "global" is window-relative plus the window origin (0,0). */
    public static int override_SDL_GetGlobalMouseState(FloatBuffer x, FloatBuffer y) { return override_SDL_GetMouseState(x, y); }

    public static long override_SDL_GetDefaultCursor() { return 0L; }
    public static long override_SDL_CreateSystemCursor(int id) { return 1L + id; }
    public static boolean override_SDL_SetCursor(long cursor) { WebHost.setCursor((int) cursor - 1); return true; }
}
