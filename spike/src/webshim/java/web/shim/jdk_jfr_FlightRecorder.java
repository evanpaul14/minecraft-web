package web.shim;

/** No JFR in the browser. */
public final class jdk_jfr_FlightRecorder {
    private jdk_jfr_FlightRecorder() {}
    public static boolean isAvailable() { return false; }
}
