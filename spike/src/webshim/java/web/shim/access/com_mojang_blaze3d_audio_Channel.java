package web.shim.access;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.sounds.AudioStream;

/** Bridges to private {@code Channel} members (see RedirectTransformer.rewriteAccessCalls). Never executed. */
public final class com_mojang_blaze3d_audio_Channel {
    private com_mojang_blaze3d_audio_Channel() {}

    public static native void field_set_stream(Channel self, AudioStream stream);
    public static native void field_set_streamingBufferSize(Channel self, int size);
    public static native void pumpBuffers(Channel self, int count);
}
