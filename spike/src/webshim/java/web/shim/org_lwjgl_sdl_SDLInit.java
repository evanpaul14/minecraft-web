package web.shim;

/** There is no SDL to initialise or quit; the browser tab owns the process. */
public final class org_lwjgl_sdl_SDLInit {
    private org_lwjgl_sdl_SDLInit() {}

    public static boolean override_SDL_Init(int flags) { return true; }
    public static void override_SDL_Quit() {}
    public static boolean override_SDL_SetAppMetadataProperty(CharSequence name, CharSequence value) { return true; }
}
