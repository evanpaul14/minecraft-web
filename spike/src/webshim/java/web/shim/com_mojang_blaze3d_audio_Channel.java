package web.shim;

import com.mojang.blaze3d.audio.Channel;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/**
 * Streams (music, records) are decoded by JOrbis on the client thread whenever a queued buffer finishes. Vanilla queues four
 * 1 s buffers, so every second one frame took ~30 ms longer. Here: sixteen 0.25 s buffers, the same 4 s of lead time against
 * client stalls, a quarter of the decode work per refill (Channel.updateStream refills as many buffers as were processed).
 */
public final class com_mojang_blaze3d_audio_Channel {
    private com_mojang_blaze3d_audio_Channel() {}

    private static final int QUEUED = 16, PER_SECOND = 4;

    public static void override_attachBufferStream(Channel self, AudioStream stream) {
        AudioFormat f = stream.getFormat();
        int frame = Math.max(1, f.getSampleSizeInBits() / 8 * f.getChannels());
        int frames = Math.max(1, (int) (f.getSampleRate() / PER_SECOND));
        web.shim.access.com_mojang_blaze3d_audio_Channel.field_set_stream(self, stream);
        web.shim.access.com_mojang_blaze3d_audio_Channel.field_set_streamingBufferSize(self, frames * frame);
        web.shim.access.com_mojang_blaze3d_audio_Channel.pumpBuffers(self, QUEUED);
    }
}
