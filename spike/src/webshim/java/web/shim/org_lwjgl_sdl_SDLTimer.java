package web.shim;

public final class org_lwjgl_sdl_SDLTimer {
    private org_lwjgl_sdl_SDLTimer() {}

    public static long override_SDL_GetTicksNS() { return (long) WebHost.nowNs(); }
}
