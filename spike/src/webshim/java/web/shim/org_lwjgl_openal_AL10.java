package web.shim;

import java.nio.ByteBuffer;

/**
 * The OpenAL 1.0 calls com.mojang.blaze3d.audio makes (Channel, SoundBuffer, Listener, Library), forwarded to WebAudio
 * (harness/audio.js). Errors are never raised: alGetError is always AL_NO_ERROR.
 */
public final class org_lwjgl_openal_AL10 {
    private org_lwjgl_openal_AL10() {}

    private static final int AL_POSITION = 0x1004, AL_ORIENTATION = 0x100F;

    public static int override_alGetError() { return 0; }
    public static void override_alEnable(int cap) {}

    public static void override_alGenBuffers(int[] ids) { for (int i = 0; i < ids.length; i++) ids[i] = WebAudio.genBuffer(); }
    public static void override_alDeleteBuffers(int[] ids) { for (int id : ids) if (id != 0) WebAudio.deleteBuffer(id); }
    public static void override_alBufferData(int buffer, int format, ByteBuffer data, int freq) {
        WebAudio.bufferData(buffer, format, data, freq);
    }

    public static void override_alGenSources(int[] ids) { for (int i = 0; i < ids.length; i++) ids[i] = WebAudio.genSource(); }
    public static void override_alDeleteSources(int[] ids) { for (int id : ids) if (id != 0) WebAudio.deleteSource(id); }
    public static void override_alSourcePlay(int source) { WebAudio.sourcePlay(source); }
    public static void override_alSourcePause(int source) { WebAudio.sourcePause(source); }
    public static void override_alSourceStop(int source) { WebAudio.sourceStop(source); }
    public static void override_alSourcei(int source, int param, int value) { WebAudio.sourcei(source, param, value); }
    public static void override_alSourcef(int source, int param, float value) { WebAudio.sourcef(source, param, value); }
    public static void override_alSourcefv(int source, int param, float[] v) {
        if (v.length >= 3) WebAudio.source3f(source, param, v[0], v[1], v[2]);
    }
    public static int override_alGetSourcei(int source, int param) { return WebAudio.getSourcei(source, param); }
    public static void override_alSourceQueueBuffers(int source, int[] buffers) {
        for (int b : buffers) WebAudio.queueBuffer(source, b);
    }
    public static void override_alSourceUnqueueBuffers(int source, int[] buffers) {
        for (int i = 0; i < buffers.length; i++) buffers[i] = WebAudio.unqueueBuffer(source);
    }

    public static void override_alListener3f(int param, float x, float y, float z) { WebAudio.listener3f(param, x, y, z); }
    public static void override_alListenerfv(int param, float[] v) {
        if (param == AL_ORIENTATION && v.length >= 6) WebAudio.listenerOrientation(v[0], v[1], v[2], v[3], v[4], v[5]);
        else if (param == AL_POSITION && v.length >= 3) WebAudio.listener3f(param, v[0], v[1], v[2]);
    }
}
