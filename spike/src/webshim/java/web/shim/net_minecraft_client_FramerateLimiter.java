package web.shim;

/**
 * The frame cap (Max Framerate slider, AFK/minimised limits) on the web. Vanilla parks for most of the wait and spins the
 * rest; here park returns at once on the main thread, so it spun on the page thread up to the target. The mesher fiber and
 * the browser could not use that idle time, their work landed in the next frame, and frames overran: a 60 cap gave
 * ~50 fps (p50 18 ms, p90 33 ms; run fl1). This waits with short sleeps (the runtime runs waits under 4 ms on
 * MessageChannel turns, see teavmAsync.offer) so other tasks run meanwhile, and keeps a fixed cadence: the next target is
 * the previous target plus one frame, resynced only after an overrun of more than a whole frame.
 */
public final class net_minecraft_client_FramerateLimiter {
    private net_minecraft_client_FramerateLimiter() {}

    private static long target;
    private static int lastLimit;

    public static void override_limitDisplayFPS(int fps) {
        long frame = 1_000_000_000L / Math.max(1, fps);
        long now = System.nanoTime();
        if (fps != lastLimit || now - (target + frame) > frame) target = now; // new limit, or far behind: restart the cadence
        lastLimit = fps;
        target += frame;
        long rem;
        while ((rem = target - System.nanoTime()) > 0) {
            if (rem >= 1_000_000L) {
                try { Thread.sleep(rem / 1_000_000L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
            // under 1 ms left: spin (not worth a task turn)
        }
    }
}
