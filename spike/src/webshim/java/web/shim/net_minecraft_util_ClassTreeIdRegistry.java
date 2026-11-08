package web.shim;

import net.minecraft.util.ClassTreeIdRegistry;

/**
 * Entity data ids are numbered per class on top of the superclass's last id, which only works when the superclass's static
 * initializer (where it registers its ids) has already run. In this build a subclass can initialize first, so every class
 * numbered from 0 and SynchedEntityData later failed with "Data value id is too big". Initialize the superclass before
 * numbering a class, as the JVM's class-init order would.
 */
public final class net_minecraft_util_ClassTreeIdRegistry {
    private net_minecraft_util_ClassTreeIdRegistry() {}

    public static int override_define(ClassTreeIdRegistry self, Class<?> cls) {
        Class<?> sup = cls.getSuperclass();
        if (sup != null && sup != Object.class) {
            try { Class.forName(sup.getName()); } catch (Throwable t) { System.out.println("[idreg] cannot initialize " + sup.getName() + ": " + t); }
        }
        int id = self.define(cls);
        if (cls.getName().contains("Minecart") || cls.getName().endsWith(".VehicleEntity")) System.out.println("[idreg] define " + cls.getName() + " -> " + id);
        return id;
    }
}
