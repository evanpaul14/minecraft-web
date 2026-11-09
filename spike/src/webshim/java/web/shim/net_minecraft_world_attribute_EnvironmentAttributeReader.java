package web.shim;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeReader;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;

/**
 * NaturalSpawner.createState looks up NATURAL_MOB_SPAWNS (a biome lookup through BiomeManager's fiddled zoom) for every
 * loaded entity on every server tick, and ChunkGenerator.getMobsAt (the Vec3 overload) for every spawn attempt. In the worker
 * that was ~40% of all its CPU once ~950 chunks were loaded (profile pace4: 133 s + 43 s of 448 s), and the
 * answer only changes with the biome. Cache it per 4x4x4 cell (biomes are stored per cell) for a few seconds; every other
 * attribute goes straight through. Per block position missed almost always (entities move; run pace4: no gain). Near a biome
 * border the cell's cached answer can differ from vanilla's per-block fiddled biome; the value only weights natural spawning
 * (spawn costs exist in a few Nether biomes).
 *
 * <p>AMBIENT_PARTICLES (ClientLevel.doAnimateTick, ~1330 random blocks around the player per client tick: ash, spores, ...)
 * is cached the same way on the page: it was 15% of all page CPU in the world (profile f1-pprof1), a third of the client
 * tick, which is what limits the page's frame rate. Calls inside shim classes are not redirected, so {@code self.getValue} reaches
 * the original.
 */
public final class net_minecraft_world_attribute_EnvironmentAttributeReader {
    private net_minecraft_world_attribute_EnvironmentAttributeReader() {}

    private static final long TTL_MILLIS = 30_000;
    private static final int MAX_ENTRIES = 50_000;
    /** One cache per reader (each dimension has its own). */
    private static final java.util.IdentityHashMap<EnvironmentAttributeReader, Cache> caches = new java.util.IdentityHashMap<>();

    private static final class Cache {
        final Long2ObjectOpenHashMap<Object> values = new Long2ObjectOpenHashMap<>();
        long start;
    }

    public static <V> V override_getValue(EnvironmentAttributeReader self, EnvironmentAttribute<V> attribute, BlockPos pos) {
        if (!cachedAttribute(attribute)) return self.getValue(attribute, pos);
        return cached(self, attribute, pos.getX(), pos.getY(), pos.getZ(), pos, null);
    }

    public static <V> V override_getValue(EnvironmentAttributeReader self, EnvironmentAttribute<V> attribute, Vec3 pos) {
        if (!cachedAttribute(attribute)) return self.getValue(attribute, pos);
        return cached(self, attribute, net.minecraft.util.Mth.floor(pos.x), net.minecraft.util.Mth.floor(pos.y), net.minecraft.util.Mth.floor(pos.z), null, pos);
    }

    /** Attributes that are pure biome lookups, asked for at many positions per tick. */
    private static boolean cachedAttribute(EnvironmentAttribute<?> attribute) {
        return attribute == EnvironmentAttributes.NATURAL_MOB_SPAWNS || attribute == EnvironmentAttributes.AMBIENT_PARTICLES;
    }

    @SuppressWarnings("unchecked")
    private static <V> V cached(EnvironmentAttributeReader self, EnvironmentAttribute<V> attribute, int x, int y, int z, BlockPos blockPos, Vec3 vecPos) {
        long now = System.currentTimeMillis();
        Cache c = caches.get(self);
        if (c == null) caches.put(self, c = new Cache());
        Long2ObjectOpenHashMap<Object> cache = c.values;
        if (now - c.start > TTL_MILLIS || cache.size() > MAX_ENTRIES) {
            cache.clear();
            c.start = now;
        }
        // Low bit: which attribute (both live in the same per-dimension map).
        long key = BlockPos.asLong(x >> 2, y >> 2, z >> 2) << 1 | (attribute == EnvironmentAttributes.AMBIENT_PARTICLES ? 1 : 0);
        Object v = cache.get(key);
        if (v == null) {
            v = blockPos != null ? self.getValue(attribute, blockPos) : self.getValue(attribute, vecPos);
            cache.put(key, v);
        }
        return (V) v;
    }
}
