package web.shim.access;

import com.mojang.blaze3d.audio.SoundBuffer;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceProvider;

/** Bridges to private {@code SoundBufferLibrary} fields (see RedirectTransformer.rewriteAccessCalls). Never executed. */
public final class net_minecraft_client_sounds_SoundBufferLibrary {
    private net_minecraft_client_sounds_SoundBufferLibrary() {}

    public static native ResourceProvider field_get_resourceManager(SoundBufferLibrary self);
    public static native Map<Identifier, CompletableFuture<SoundBuffer>> field_get_cache(SoundBufferLibrary self);
}
