package web.shim;

import net.minecraft.client.sounds.SoundEngine;

/** Once per client tick, before the sound engine ticks: install sound files fetched since the last tick (WebAssets). */
public final class net_minecraft_client_sounds_SoundEngine {
    private net_minecraft_client_sounds_SoundEngine() {}

    public static void override_tick(SoundEngine self, boolean paused) {
        WebAssets.poll();
        self.tick(paused);
    }
}
