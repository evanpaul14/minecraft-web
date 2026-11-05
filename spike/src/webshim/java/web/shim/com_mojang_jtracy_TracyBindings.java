package web.shim;

/** Tracy profiler bindings are native; every call becomes a no-op on the web. */
public final class com_mojang_jtracy_TracyBindings {
    private com_mojang_jtracy_TracyBindings() {}

    public static void override_startup() { }
    public static void override_shutdown() { }
    public static void override_markFrame(long a) { }
    public static void override_markFrameStart(long a) { }
    public static void override_markFrameEnd(long a) { }
    public static int override_beginZone(String a, String b, String c, int d) { return 0; }
    public static int override_frameImage(java.nio.ByteBuffer a, int b, int c, int d, boolean e) { return 0; }
    public static void override_endZone(int a) { }
    public static void override_addZoneText(int a, String b) { }
    public static void override_setZoneColor(int a, int b) { }
    public static void override_addZoneValue(int a, long b) { }
    public static long override_mallocNamed(long a, long b, int c) { return 0; }
    public static long override_freeNamed(long a, long b) { return 0; }
    public static void override_setThreadName(String a, int b) { }
    public static void override_plotValue(long a, double b) { }
    public static long override_leakName(String a) { return 0; }
    public static void override_appInfo(String a) { }
    public static void override_message(String a) { }
    public static void override_messageColored(String a, int b) { }
    public static void override_newGpuContext(int a, long b, float c, int d, int e) { }
    public static void override_setGpuContextName(int a, String b) { }
    public static int override_beginGpuZone(int a, int b, String c, String d, String e, int f) { return 0; }
    public static int override_endGpuZone(int a, int b) { return 0; }
    public static int override_submitQueryTimestamp(int a, int b, long c) { return 0; }
    public static void override_sectionSetup(int a, String b) { }
    public static int override_sectionEnter(int a, String b) { return 0; }
    public static void override_sectionLeave(int a) { }
}
