package web.shim;

/** The real class looks up a LWJGL debug allocator through MethodHandles; emulated native memory has nothing to untrack. */
public final class com_mojang_blaze3d_platform_DebugMemoryUntracker {
    private com_mojang_blaze3d_platform_DebugMemoryUntracker() {}

    public static void override_untrack(long address) {}
}
