package web.shim;

import com.mojang.blaze3d.audio.SoundBuffer;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;

/**
 * Sound files are fetched on demand (WebAssets): both entry points wait for the file's bytes (already-fetched files and files
 * from other packs are ready at once). Streams then run the vanilla method (called from shim code, so not redirected again);
 * whole files are decoded by the browser (WebSoundDecoder).
 */
public final class net_minecraft_client_sounds_SoundBufferLibrary {
    private net_minecraft_client_sounds_SoundBufferLibrary() {}

    private static String key(Identifier id) { return id.getNamespace() + "/" + id.getPath(); }

    /**
     * Whole-file sounds: decoded by the browser (WebSoundDecoder) unless that is switched off, then by vanilla's JOrbis path.
     * The native future goes into the library's own cache, so clear() releases its buffer as usual.
     */
    public static CompletableFuture<SoundBuffer> override_getCompleteBuffer(SoundBufferLibrary self, Identifier id) {
        Map<Identifier, CompletableFuture<SoundBuffer>> cache = web.shim.access.net_minecraft_client_sounds_SoundBufferLibrary.field_get_cache(self);
        CompletableFuture<SoundBuffer> cached = cache.get(id);
        if (cached != null) return cached;
        CompletableFuture<Void> ready = WebAssets.ensure(key(id));
        if (!WebSoundDecoder.enabled()) {
            if (ready.isDone()) return WebSoundDecoder.jorbis(self, id);
            return ready.thenCompose(v -> WebSoundDecoder.jorbis(self, id));
        }
        CompletableFuture<SoundBuffer> f = ready.isDone() ? WebSoundDecoder.start(self, id)
            : ready.thenCompose(v -> WebSoundDecoder.start(self, id));
        cache.put(id, f);
        return f;
    }

    public static CompletableFuture<AudioStream> override_getStream(SoundBufferLibrary self, Identifier id, boolean looping) {
        CompletableFuture<Void> ready = WebAssets.ensure(key(id));
        if (ready.isDone()) return self.getStream(id, looping);
        return ready.thenCompose(v -> self.getStream(id, looping));
    }
}
