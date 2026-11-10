package web.shim.access;

/** Bridge to the private nested {@code Library.CountingChannelPool} (see RedirectTransformer.rewriteAccessNew). Never executed. */
public final class com_mojang_blaze3d_audio_Library$CountingChannelPool {
    private com_mojang_blaze3d_audio_Library$CountingChannelPool() {}

    /** {@code new Library.CountingChannelPool(limit)}, typed Object because the shim cannot name it. */
    public static native Object _new(int limit);
}
