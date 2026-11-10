package web.shim;

import com.mojang.blaze3d.audio.SoundBuffer;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;

/**
 * Sound files are fetched on demand (WebAssets): both entry points wait for the file's bytes, then run the vanilla method
 * (called from shim code, so not redirected again), which opens and decodes it as usual. Already-fetched files and files from
 * other packs go straight through.
 */
public final class net_minecraft_client_sounds_SoundBufferLibrary {
    private net_minecraft_client_sounds_SoundBufferLibrary() {}

    private static String key(Identifier id) { return id.getNamespace() + "/" + id.getPath(); }

    public static CompletableFuture<SoundBuffer> override_getCompleteBuffer(SoundBufferLibrary self, Identifier id) {
        CompletableFuture<Void> ready = WebAssets.ensure(key(id));
        if (ready.isDone()) return self.getCompleteBuffer(id);
        return ready.thenCompose(v -> self.getCompleteBuffer(id));
    }

    public static CompletableFuture<AudioStream> override_getStream(SoundBufferLibrary self, Identifier id, boolean looping) {
        CompletableFuture<Void> ready = WebAssets.ensure(key(id));
        if (ready.isDone()) return self.getStream(id, looping);
        return ready.thenCompose(v -> self.getStream(id, looping));
    }
}
