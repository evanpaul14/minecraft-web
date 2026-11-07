package web.shim;

import net.minecraft.client.sounds.SoundEngineExecutor;

/**
 * The sound thread loops on managedBlock/waitForTasks. Threads here are cooperative fibers and park returns at once, so
 * the loop busy-spins and starves the render fiber. There is no audio yet (Phase 5): the thread exits immediately.
 */
public final class net_minecraft_client_sounds_SoundEngineExecutor {
    private net_minecraft_client_sounds_SoundEngineExecutor() {}

    public static void override_run(SoundEngineExecutor self) {}
}
