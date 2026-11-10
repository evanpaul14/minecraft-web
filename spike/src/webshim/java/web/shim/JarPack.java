package web.shim;

import java.io.InputStream;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.FixedPathPackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;

/**
 * The vanilla pack reads the game jar through NIO paths found via {@code .mcassetsroot}, which a page cannot provide.
 * Its resources come from the jar index the host supplies ({@link Resources}) instead. Other packs keep their own code.
 */
final class JarPack {
    private JarPack() {}

    /** Only the pack with id "vanilla" is the jar root; built-in alternatives (programmer art, ...) have their own subtrees. */
    static boolean serves(PackResources pack) {
        return pack instanceof FixedPathPackResources && "vanilla".equals(pack.packId());
    }

    private static IoSupplier<InputStream> supplier(String path) {
        return () -> {
            InputStream in = Resources.open(path);
            if (in == null) throw new java.io.FileNotFoundException(path);
            return in;
        };
    }

    static IoSupplier<InputStream> root(String[] parts) {
        String path = String.join("/", parts);
        return Resources.exists(path) ? supplier(path) : null;
    }

    static IoSupplier<InputStream> resource(PackType type, Identifier id) {
        String path = type.getDirectory() + "/" + id.getNamespace() + "/" + id.getPath();
        if (Resources.exists(path)) return supplier(path);
        return type == PackType.CLIENT_RESOURCES ? asset(id.getNamespace() + "/" + id.getPath()) : null;
    }

    /**
     * Client assets that are not in the jar (sounds.json, sounds, fonts) come from the asset index, as the external asset
     * directory does on desktop: installed under /game/assets by {@link WebAssets}.
     */
    private static IoSupplier<InputStream> asset(String key) {
        if (!WebAssets.KEYS.contains(key)) return null;
        java.nio.file.Path p = java.nio.file.Path.of(WebAssets.ROOT + key);
        return () -> java.nio.file.Files.newInputStream(p);
    }

    static Set<String> namespaces(PackType type) {
        String base = type.getDirectory() + "/";
        Set<String> out = new TreeSet<>();
        for (String path : Resources.index().tailSet(base)) {
            if (!path.startsWith(base)) break;
            int slash = path.indexOf('/', base.length());
            if (slash > 0) out.add(path.substring(base.length(), slash));
        }
        return out;
    }

    static void list(PackType type, String namespace, String prefix, PackResources.ResourceOutput output) {
        String base = type.getDirectory() + "/" + namespace + "/";
        String from = base + prefix + "/";
        SortedSet<String> tail = Resources.index().tailSet(from);
        for (String path : tail) {
            if (!path.startsWith(from)) break;
            Identifier id = Identifier.tryBuild(namespace, path.substring(base.length()));
            if (id != null) output.accept(id, supplier(path));
        }
        if (type != PackType.CLIENT_RESOURCES) return;
        String key = namespace + "/" + prefix + "/";
        for (String k : WebAssets.KEYS.tailSet(key)) {
            if (!k.startsWith(key)) break;
            if (Resources.exists(base + k.substring(namespace.length() + 1))) continue; // the jar's copy wins
            Identifier id = Identifier.tryBuild(namespace, k.substring(namespace.length() + 1));
            if (id != null) output.accept(id, asset(k));
        }
    }
}
