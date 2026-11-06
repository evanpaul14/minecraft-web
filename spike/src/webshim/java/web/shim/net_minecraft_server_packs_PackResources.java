package web.shim;

import java.io.InputStream;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;

/** Resource managers reach packs through this interface; the vanilla pack is served from the jar index, others as usual. */
public final class net_minecraft_server_packs_PackResources {
    private net_minecraft_server_packs_PackResources() {}

    public static IoSupplier<InputStream> override_getResource(PackResources self, PackType type, Identifier id) {
        return JarPack.serves(self) ? JarPack.resource(type, id) : self.getResource(type, id);
    }

    public static void override_listResources(PackResources self, PackType type, String namespace, String prefix,
                                              PackResources.ResourceOutput output) {
        if (JarPack.serves(self)) JarPack.list(type, namespace, prefix, output);
        else self.listResources(type, namespace, prefix, output);
    }

    public static Set<String> override_getNamespaces(PackResources self, PackType type) {
        return JarPack.serves(self) ? JarPack.namespaces(type) : self.getNamespaces(type);
    }
}
