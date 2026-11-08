package web.shim;

/** Keyboard modifier and text-input state from the browser host. */
public final class org_lwjgl_sdl_SDLKeyboard {
    private org_lwjgl_sdl_SDLKeyboard() {}

    public static short override_SDL_GetModState() { return (short) WebHost.mods(); }
    public static boolean override_SDL_StartTextInput(long window) { WebHost.setTextInput(true); return true; }
    public static boolean override_SDL_StopTextInput(long window) { WebHost.setTextInput(false); return true; }
    public static boolean override_SDL_ClearComposition(long window) { return true; }

    // Key display names (tutorial hints, controls screen). The native SDL library does not exist here, so map the common
    // US-layout scancodes to keycodes ourselves; anything else reports "no key" and is shown as unknown.
    public static int override_SDL_GetKeyFromScancode(int scancode, short modstate, boolean keyEvent) {
        if (scancode >= 4 && scancode <= 29) return 'a' + (scancode - 4);
        if (scancode >= 30 && scancode <= 38) return '1' + (scancode - 30);
        if (scancode == 39) return '0';
        if (scancode == 44) return ' ';
        return 0;
    }

    public static String override_SDL_GetKeyName(int key) {
        if (key == ' ') return "Space";
        if (key > 0) return new String(Character.toChars(Character.toUpperCase(key)));
        return "";
    }
}
