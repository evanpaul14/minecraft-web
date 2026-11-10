package web.shim;

import net.minecraft.client.sounds.SoundEngineExecutor;

/**
 * The sound thread loops on managedBlock/waitForTasks. Threads here are cooperative fibers on one JS thread and park only
 * sleeps, so a dedicated sound fiber would wake hundreds of times a second for nothing. Instead the thread exits at once and
 * {@link Inline} reports every thread as the executor's own, so BlockableEventLoop.execute runs sound tasks inline on the
 * caller (the client thread for ticks and play requests). The OpenAL calls they make are cheap host calls (harness/audio.js).
 */
public final class net_minecraft_client_sounds_SoundEngineExecutor {
    private net_minecraft_client_sounds_SoundEngineExecutor() {}

    public static void override_run(SoundEngineExecutor self) {}

    public static SoundEngineExecutor override__new() { return new Inline(); }

    public static final class Inline extends SoundEngineExecutor {
        @Override protected Thread getRunningThread() { return Thread.currentThread(); }
    }
}
