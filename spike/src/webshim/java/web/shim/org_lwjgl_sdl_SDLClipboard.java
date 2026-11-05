package web.shim;

/** Clipboard text. Reads return the host's cached copy (browsers only allow async reads); writes go to the clipboard API. */
public final class org_lwjgl_sdl_SDLClipboard {
    private org_lwjgl_sdl_SDLClipboard() {}

    public static String override_SDL_GetClipboardText() { return WebHost.clipboard(); }
    public static boolean override_SDL_SetClipboardText(CharSequence text) {
        WebHost.setClipboard(text == null ? "" : text.toString());
        return true;
    }
}
