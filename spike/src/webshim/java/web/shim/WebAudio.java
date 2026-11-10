package web.shim;

import java.nio.ByteBuffer;
import org.teavm.jso.JSBody;
import org.teavm.jso.typedarrays.Int8Array;

/** Java view of {@code globalThis.mcwebAudio} (harness/audio.js), an OpenAL subset on WebAudio. Main page only. */
public final class WebAudio {
    private WebAudio() {}

    @JSBody(script = "return !!(globalThis.mcwebAudio && mcwebAudio.available());") public static native boolean available();
    @JSBody(script = "return mcwebAudio.init();") public static native int init();

    @JSBody(script = "return mcwebAudio.genBuffer();") public static native int genBuffer();
    @JSBody(params = "id", script = "mcwebAudio.deleteBuffer(id);") public static native void deleteBuffer(int id);
    @JSBody(params = {"id", "format", "data", "rate"}, script = "mcwebAudio.bufferData(id, format, data, rate);")
    private static native void bufferData(int id, int format, Int8Array data, int rate);

    @JSBody(script = "return mcwebAudio.genSource();") public static native int genSource();
    @JSBody(params = "id", script = "mcwebAudio.deleteSource(id);") public static native void deleteSource(int id);
    @JSBody(params = "id", script = "mcwebAudio.sourcePlay(id);") public static native void sourcePlay(int id);
    @JSBody(params = "id", script = "mcwebAudio.sourcePause(id);") public static native void sourcePause(int id);
    @JSBody(params = "id", script = "mcwebAudio.sourceStop(id);") public static native void sourceStop(int id);
    @JSBody(params = {"id", "p", "v"}, script = "mcwebAudio.sourcei(id, p, v);") public static native void sourcei(int id, int p, int v);
    @JSBody(params = {"id", "p", "v"}, script = "mcwebAudio.sourcef(id, p, v);") public static native void sourcef(int id, int p, float v);
    @JSBody(params = {"id", "p", "x", "y", "z"}, script = "mcwebAudio.source3f(id, p, x, y, z);")
    public static native void source3f(int id, int p, float x, float y, float z);
    @JSBody(params = {"id", "p"}, script = "return mcwebAudio.getSourcei(id, p);") public static native int getSourcei(int id, int p);
    @JSBody(params = {"id", "buf"}, script = "mcwebAudio.queueBuffer(id, buf);") public static native void queueBuffer(int id, int buf);
    @JSBody(params = "id", script = "return mcwebAudio.unqueueBuffer(id);") public static native int unqueueBuffer(int id);

    @JSBody(params = {"p", "x", "y", "z"}, script = "mcwebAudio.listener3f(p, x, y, z);")
    public static native void listener3f(int p, float x, float y, float z);
    @JSBody(params = {"fx", "fy", "fz", "ux", "uy", "uz"}, script = "mcwebAudio.listenerOrientation(fx, fy, fz, ux, uy, uz);")
    public static native void listenerOrientation(float fx, float fy, float fz, float ux, float uy, float uz);

    /** Copies the buffer's remaining bytes (PCM, little endian) to the host. */
    public static void bufferData(int id, int format, ByteBuffer data, int rate) {
        byte[] tmp = new byte[data.remaining()];
        data.duplicate().get(tmp);
        bufferData(id, format, Int8Array.copyFromJavaArray(tmp), rate);
    }
}
