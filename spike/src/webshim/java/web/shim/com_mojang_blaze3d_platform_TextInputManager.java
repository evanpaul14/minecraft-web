package web.shim;

/** The IME candidate-window rectangle has no web equivalent (yet); composition goes through the host's text events. */
public final class com_mojang_blaze3d_platform_TextInputManager {
    private com_mojang_blaze3d_platform_TextInputManager() {}

    public static void override_applyTextInputArea(Object self) {}
}
