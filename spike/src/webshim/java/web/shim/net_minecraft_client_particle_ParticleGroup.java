package web.shim;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;

/** Diagnostic: name the particle class whose tick() throws (TeaVM traces are not symbolized). The exception is rethrown unchanged. */
public final class net_minecraft_client_particle_ParticleGroup {
    private net_minecraft_client_particle_ParticleGroup() {}

    public static void override_tickParticle(ParticleGroup<?> self, Particle particle) {
        try {
            particle.tick();
        } catch (Throwable t) {
            System.out.println("[particle] tick failed: " + particle.getClass().getName() + ": " + t);
            throw t;
        }
    }
}
