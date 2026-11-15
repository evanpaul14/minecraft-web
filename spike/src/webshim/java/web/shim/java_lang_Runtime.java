package web.shim;

import java.io.IOException;

public final class java_lang_Runtime {
    private java_lang_Runtime() {}

    public static void addShutdownHook(Runtime self, Thread hook) {}
    public static boolean removeShutdownHook(Runtime self, Thread hook) { return false; }
    /**
     * Memory figures for F3 ("Mem", "Allocated", "Allocation rate") and the system report. TeaVM's own totalMemory/freeMemory
     * describe its linear-memory GC and mean nothing for WasmGC, where Java objects live on the V8 heap, so read that heap:
     * Chrome's performance.memory (coarse, but it moves with every GC). Other browsers have none: fixed 2 GiB, nothing used.
     * Native buffers (ByteBuffer.allocateDirect, GPU memory) are not on this heap and are not counted.
     */
    @org.teavm.jso.JSBody(script = "var m = performance.memory; return m ? m.jsHeapSizeLimit : 0;")
    private static native double heapLimit();
    @org.teavm.jso.JSBody(script = "var m = performance.memory; return m ? m.totalJSHeapSize : 0;")
    private static native double heapTotal();
    @org.teavm.jso.JSBody(script = "var m = performance.memory; return m ? m.usedJSHeapSize : 0;")
    private static native double heapUsed();

    public static long maxMemory(Runtime self) { double l = heapLimit(); return l > 0 ? (long) l : 2L << 30; }
    public static long override_totalMemory(Runtime self) { double t = heapTotal(); return t > 0 ? (long) t : 2L << 30; }
    public static long override_freeMemory(Runtime self) { long free = override_totalMemory(self) - (long) heapUsed(); return free < 0 ? 0 : free; }
    public static Process exec(Runtime self, String command) throws IOException { throw new IOException("Cannot run a process on the web"); }
    public static Process exec(Runtime self, String[] cmdarray, String[] envp) throws IOException { throw new IOException("Cannot run a process on the web"); }
}
