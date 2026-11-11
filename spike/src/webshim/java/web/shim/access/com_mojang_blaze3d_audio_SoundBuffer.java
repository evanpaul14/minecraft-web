package web.shim.access;

import com.mojang.blaze3d.audio.SoundBuffer;
import java.nio.ByteBuffer;

/** Bridges to private {@code SoundBuffer} fields (see RedirectTransformer.rewriteAccessCalls). Never executed. */
public final class com_mojang_blaze3d_audio_SoundBuffer {
    private com_mojang_blaze3d_audio_SoundBuffer() {}

    public static native void field_set_data(SoundBuffer self, ByteBuffer data);
    public static native void field_set_hasAlBuffer(SoundBuffer self, boolean has);
    public static native void field_set_alBuffer(SoundBuffer self, int id);
}
