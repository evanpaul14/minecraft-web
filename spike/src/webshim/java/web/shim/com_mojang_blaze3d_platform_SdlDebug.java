package web.shim;

/** SDL log redirection needs a native callback; there is no SDL on the web. */
public final class com_mojang_blaze3d_platform_SdlDebug {
    private com_mojang_blaze3d_platform_SdlDebug() {}

    public static void override_init() {}
}
