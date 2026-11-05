package web.shim;

public final class org_lwjgl_sdl_SDLPlatform {
    private org_lwjgl_sdl_SDLPlatform() {}

    public static String override_SDL_GetPlatform() { return "Web"; }
}
