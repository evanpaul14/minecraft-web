package web.shim;

import com.mojang.blaze3d.audio.SoundBuffer;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.teavm.jso.JSBody;
import org.teavm.jso.typedarrays.Int32Array;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * Whole-file sounds (everything not marked "stream" in sounds.json: ~4,800 files) are decoded by the browser instead of JOrbis.
 * Vanilla decodes a sound the first time it plays, on {@code Util.nonCriticalIoPool()}, which runs inline here, so each first
 * play stalled the client thread for the whole decode (a few seconds of cave or underwater ambience: est. 100-600 ms).
 * {@code AudioContext.decodeAudioData} decodes off the page's thread; the resulting AudioBuffer goes straight into the
 * OpenAL buffer id (harness/audio.js), and the game gets a {@link SoundBuffer} already bound to it (no PCM in Java).
 * Results are collected once per client tick ({@link #poll}, from net_minecraft_client_sounds_SoundEngine). A failed decode
 * falls back to vanilla's JOrbis path. {@code globalThis.mcwebNativeSoundDecode = false} turns this off (A/B runs); both
 * paths report their decode times in the [sound] line.
 */
public final class WebSoundDecoder {
    private WebSoundDecoder() {}

    private static final class Pending {
        final SoundBufferLibrary library;
        final Identifier id;
        final CompletableFuture<SoundBuffer> future = new CompletableFuture<>();
        Pending(SoundBufferLibrary library, Identifier id) { this.library = library; this.id = id; }
    }

    private static final Map<Integer, Pending> PENDING = new HashMap<>();
    private static Boolean enabled;
    // [sound] line: native decodes (count, summed ms, max ms) and JOrbis decodes on the client thread (same).
    private static int statNative, statJorbis, statFallback;
    private static long statNativeMs, statNativeMax, statJorbisMs, statJorbisMax, statLast;

    @JSBody(script = "return !!(globalThis.mcwebAudio && mcwebAudio.decode) && globalThis.mcwebNativeSoundDecode !== false;")
    private static native boolean nativeAvailable();
    @JSBody(params = {"id", "data"}, script = "mcwebAudio.decode(id, data);")
    private static native void decode(int id, Int8Array data);
    @JSBody(script = "return mcwebAudio.takeDecoded();")
    private static native Int32Array takeDecoded();

    static boolean enabled() {
        if (enabled == null) {
            enabled = nativeAvailable();
            System.out.println("[sound] whole-file sounds decoded by " + (enabled ? "the browser (decodeAudioData)" : "JOrbis on the client thread"));
        }
        return enabled;
    }

    /** Starts a native decode of {@code id} (its bytes must be present). Completes on a later {@link #poll}. */
    static CompletableFuture<SoundBuffer> start(SoundBufferLibrary library, Identifier id) {
        byte[] bytes;
        try (InputStream in = web.shim.access.net_minecraft_client_sounds_SoundBufferLibrary.field_get_resourceManager(library).open(id)) {
            bytes = in.readAllBytes();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new CompletionException(e));
        }
        int buffer = WebAudio.genBuffer();
        Pending p = new Pending(library, id);
        PENDING.put(buffer, p);
        decode(buffer, Int8Array.copyFromJavaArray(bytes));
        return p.future;
    }

    /** Vanilla path (JOrbis, inline), timed for the [sound] line. */
    static CompletableFuture<SoundBuffer> jorbis(SoundBufferLibrary library, Identifier id) {
        long t0 = System.nanoTime();
        CompletableFuture<SoundBuffer> f = library.getCompleteBuffer(id);
        if (f.isDone()) {
            long ms = (System.nanoTime() - t0) / 1_000_000;
            statJorbis++;
            statJorbisMs += ms;
            if (ms > statJorbisMax) statJorbisMax = ms;
        }
        return f;
    }

    /** Client thread, once per tick: hands finished decodes to the game. */
    public static void poll() {
        if (!PENDING.isEmpty()) {
            Int32Array done = takeDecoded();
            if (done != null) {
                for (int i = 0; i + 5 <= done.getLength(); i += 5) {
                    finish(done.get(i), done.get(i + 1), done.get(i + 2), done.get(i + 3), done.get(i + 4));
                }
            }
        }
        long now = System.currentTimeMillis();
        if (now - statLast >= 10_000 && (statNative > 0 || statJorbis > 0 || statFallback > 0)) {
            System.out.println("[sound] decodes: native " + statNative + " (" + statNativeMs + " ms off-thread, max " + statNativeMax
                + " ms), JOrbis on client thread " + statJorbis + " (" + statJorbisMs + " ms, max " + statJorbisMax + " ms), fallbacks "
                + statFallback);
            statLast = now;
            statNative = statJorbis = statFallback = 0;
            statNativeMs = statNativeMax = statJorbisMs = statJorbisMax = 0;
        }
    }

    private static void finish(int buffer, int channels, int rate, int frames, int ms) {
        Pending p = PENDING.remove(buffer);
        if (p == null) return;
        if (frames < 0) {
            // Undecodable in the browser: drop the native entry from the library's cache and let vanilla decode it.
            WebAudio.deleteBuffer(buffer);
            statFallback++;
            Map<Identifier, CompletableFuture<SoundBuffer>> cache =
                web.shim.access.net_minecraft_client_sounds_SoundBufferLibrary.field_get_cache(p.library);
            if (cache.get(p.id) == p.future) cache.remove(p.id);
            jorbis(p.library, p.id).whenComplete((b, e) -> {
                if (e != null) p.future.completeExceptionally(e); else p.future.complete(b);
            });
            return;
        }
        statNative++;
        statNativeMs += ms;
        if (ms > statNativeMax) statNativeMax = ms;
        // The constructor only reads data.limit(); the buffer is already filled on the host, so data stays null
        // (isValid() and getAlBuffer() then go by hasAlBuffer/alBuffer, as after vanilla's own upload).
        SoundBuffer b = new SoundBuffer(ByteBuffer.allocate(0), new AudioFormat(rate, 16, channels, true, false));
        web.shim.access.com_mojang_blaze3d_audio_SoundBuffer.field_set_data(b, null);
        web.shim.access.com_mojang_blaze3d_audio_SoundBuffer.field_set_alBuffer(b, buffer);
        web.shim.access.com_mojang_blaze3d_audio_SoundBuffer.field_set_hasAlBuffer(b, true);
        p.future.complete(b);
    }
}
