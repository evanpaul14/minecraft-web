package web.shim;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;

/**
 * A particle whose tick() throws is logged (with its cause chain; TeaVM traces are not symbolized) and removed, instead of
 * crashing the client as vanilla does. Object.getClass() on some particle classes traps in the WasmGC build ("dereferencing a
 * null pointer"), so the particle is not described by class. Revisit once particle failures are understood.
 */
public final class net_minecraft_client_particle_ParticleGroup {
    private net_minecraft_client_particle_ParticleGroup() {}
    private static int failures;

    public static void override_tickParticle(ParticleGroup<?> self, Particle particle) {
        if (particle == null) {
            if (failures++ < 20) System.out.println("[particle] null particle in group");
            return;
        }
        try {
            particle.tick();
        } catch (Throwable t) {
            if (failures++ < 20) {
                StringBuilder sb = new StringBuilder("[particle] tick failed, particle removed:");
                for (Throwable c = t; c != null && sb.length() < 2000; c = c.getCause()) sb.append(" <- ").append(c);
                System.out.println(sb);
            }
            particle.remove();
        }
    }
}
