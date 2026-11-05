package web.shim;

public final class org_lwjgl_sdl_SDLError {
    private org_lwjgl_sdl_SDLError() {}

    public static String override_SDL_GetError() { return ""; }
}
