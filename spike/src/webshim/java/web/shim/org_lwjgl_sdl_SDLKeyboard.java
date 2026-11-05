package web.shim;

/** Keyboard modifier and text-input state from the browser host. */
public final class org_lwjgl_sdl_SDLKeyboard {
    private org_lwjgl_sdl_SDLKeyboard() {}

    public static short override_SDL_GetModState() { return (short) WebHost.mods(); }
    public static boolean override_SDL_StartTextInput(long window) { WebHost.setTextInput(true); return true; }
    public static boolean override_SDL_StopTextInput(long window) { WebHost.setTextInput(false); return true; }
    public static boolean override_SDL_ClearComposition(long window) { return true; }
}
