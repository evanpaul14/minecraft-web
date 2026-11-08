package web.shim;

import java.util.HashMap;
import net.minecraft.util.ClassTreeIdRegistry;

/**
 * Entity data ids are numbered per class on top of the superclass's last id. That only works if a class's superclass has
 * finished its static initializer (where it registers its own ids) before the class numbers its ids, and if the entity's own
 * class is initialized before Entity.<init> sizes its data array. This build initializes classes lazily and in a different order
 * (e.g. Items.<clinit> -> EntityTypes.<clinit> -> LivingEntity.<clinit> before Entity.<clinit>), so: initialize the superclass
 * first, and keep the registry in our own null-safe map.
 */
public final class net_minecraft_util_ClassTreeIdRegistry {
    private net_minecraft_util_ClassTreeIdRegistry() {}

    private static int logged, countLogged;
    private static final HashMap<Class<?>, Integer> LAST_ID = new HashMap<>();
    private static final HashMap<Class<?>, Boolean> INITIALIZED = new HashMap<>();

    /** Initializes the whole superclass chain top-down: initializing a class here does not initialize its superclass. */
    private static void initialize(Class<?> cls) {
        if (cls == null || cls == Object.class || INITIALIZED.containsKey(cls)) return;
        initialize(cls.getSuperclass());
        if (INITIALIZED.put(cls, Boolean.TRUE) != null) return;
        try { Class.forName(cls.getName()); } catch (Throwable t) { System.out.println("[idreg] cannot initialize " + cls.getName() + ": " + t); }
    }

    public static int override_getLastIdFor(ClassTreeIdRegistry self, Class<?> cls) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            Integer id = LAST_ID.get(c);
            if (id != null) return id;
        }
        return -1;
    }

    public static int override_getCount(ClassTreeIdRegistry self, Class<?> cls) {
        initialize(cls);
        int count = override_getLastIdFor(self, cls) + 1;
        if (cls.getName().endsWith(".Chicken") && countLogged++ < 3) System.out.println("[idreg] getCount " + cls.getName() + " = " + count);
        return count;
    }

    public static int override_define(ClassTreeIdRegistry self, Class<?> cls) {
        initialize(cls.getSuperclass());
        int last = override_getLastIdFor(self, cls);
        int id = last == -1 ? 0 : last + 1;
        LAST_ID.put(cls, id);
        if (logged++ < 900) System.out.println("[idreg] define " + cls.getName() + " -> " + id);
        return id;
    }
}
