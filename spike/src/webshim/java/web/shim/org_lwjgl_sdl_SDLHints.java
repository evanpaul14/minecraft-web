package web.shim;

public final class org_lwjgl_sdl_SDLHints {
    private org_lwjgl_sdl_SDLHints() {}

    public static boolean override_SDL_SetHint(CharSequence name, CharSequence value) { return true; }
}
