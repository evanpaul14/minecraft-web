package web.shim;

import java.time.Duration;

public final class java_time_Duration {
    private java_time_Duration() {}
    public static boolean isPositive(Duration self) { return !self.isZero() && !self.isNegative(); }
    public static long toSeconds(Duration self) { return self.getSeconds(); }
}
