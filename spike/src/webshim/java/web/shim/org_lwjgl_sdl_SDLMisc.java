package web.shim;

public final class org_lwjgl_sdl_SDLMisc {
    private org_lwjgl_sdl_SDLMisc() {}

    public static boolean override_SDL_OpenURL(CharSequence url) { WebHost.openUrl(String.valueOf(url)); return true; }
}
