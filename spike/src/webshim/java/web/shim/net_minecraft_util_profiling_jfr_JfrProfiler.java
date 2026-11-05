package web.shim;

import net.minecraft.util.profiling.jfr.JvmProfiler;

/** Never reached at runtime (FlightRecorder.isAvailable() is false); cuts the JFR class graph out of the build. */
public final class net_minecraft_util_profiling_jfr_JfrProfiler {
    private net_minecraft_util_profiling_jfr_JfrProfiler() {}
    public static JvmProfiler override_getInstance() { return null; }
}
