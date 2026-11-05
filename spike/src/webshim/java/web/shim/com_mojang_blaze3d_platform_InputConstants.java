package web.shim;

public final class com_mojang_blaze3d_platform_InputConstants {
    private com_mojang_blaze3d_platform_InputConstants() {}

    /** @param scancode SDL scancode, which is what the game indexes SDL_GetKeyboardState with */
    public static boolean override_isKeyDown(int scancode) { return WebHost.keyDown(scancode); }
}
