package web.shim;

import java.io.InputStream;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.FixedPathPackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;

/** The same redirects for callers that hold the concrete class (VanillaPackResources does); see {@link JarPack}. */
public final class net_minecraft_server_packs_FixedPathPackResources {
    private net_minecraft_server_packs_FixedPathPackResources() {}

    public static IoSupplier<InputStream> override_getRootResource(FixedPathPackResources self, String[] parts) {
        return JarPack.serves(self) ? JarPack.root(parts) : self.getRootResource(parts);
    }

    public static IoSupplier<InputStream> override_getResource(FixedPathPackResources self, PackType type, Identifier id) {
        return JarPack.serves(self) ? JarPack.resource(type, id) : self.getResource(type, id);
    }

    public static void override_listResources(FixedPathPackResources self, PackType type, String namespace, String prefix,
                                              PackResources.ResourceOutput output) {
        if (JarPack.serves(self)) JarPack.list(type, namespace, prefix, output);
        else self.listResources(type, namespace, prefix, output);
    }

    public static Set<String> override_getNamespaces(FixedPathPackResources self, PackType type) {
        return JarPack.serves(self) ? JarPack.namespaces(type) : self.getNamespaces(type);
    }
}
