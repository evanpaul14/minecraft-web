package web.shim;

import java.util.HashMap;

/** LWJGL upcall stubs are native closures; on the web a "callback address" is just a key into this registry. */
public final class org_lwjgl_system_Upcalls {
    private org_lwjgl_system_Upcalls() {}

    private static final HashMap<Long, Object> REGISTRY = new HashMap<>();
    private static long next = 1;

    public static long override_upcallCreate(Object descriptor, Object callback) {
        long id = next++;
        REGISTRY.put(id, callback);
        return id;
    }

    @SuppressWarnings("unchecked")
    public static Object override_upcallGet(long address) { return REGISTRY.get(address); }

    public static void override_upcallFree(long address) { REGISTRY.remove(address); }

    /** Used by the stb write shim to invoke a registered callback. */
    static Object lookup(long address) { return REGISTRY.get(address); }
}
