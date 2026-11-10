package web.shim.access;

import com.mojang.blaze3d.audio.Library;

/** Bridges to private {@code Library} fields (see RedirectTransformer.rewriteFieldAccess). Never executed. */
public final class com_mojang_blaze3d_audio_Library {
    private com_mojang_blaze3d_audio_Library() {}

    public static native void field_set_currentDevice(Library self, long v);
    public static native void field_set_currentDeviceName(Library self, String v);
    public static native void field_set_context(Library self, long v);
    public static native void field_set_supportsDisconnections(Library self, boolean v);
    /** The field type is the package-private Library.ChannelPool; values come from WebAudioPools.create. */
    public static native void field_set_staticChannels(Library self, Object v);
    public static native void field_set_streamingChannels(Library self, Object v);
    public static native Object field_get_staticChannels(Library self);
    public static native Object field_get_streamingChannels(Library self);
}
