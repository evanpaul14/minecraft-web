package web.shim.access;

/** Bridge to the package-private record {@code MinecraftServicesKeyInfo.KeySetResponse} (see RedirectTransformer.rewriteAccessNew). Never executed. */
public final class com_mojang_authlib_services_MinecraftServicesKeyInfo$KeySetResponse {
    private com_mojang_authlib_services_MinecraftServicesKeyInfo$KeySetResponse() {}

    /** {@code new KeySetResponse(profilePropertyKeys, playerCertificateKeys)} (lists of KeyData), typed Object because the shim cannot name it. */
    public static native Object _new(java.util.List<?> profilePropertyKeys, java.util.List<?> playerCertificateKeys);
}
