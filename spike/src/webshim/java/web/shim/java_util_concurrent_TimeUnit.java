package web.shim;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

public final class java_util_concurrent_TimeUnit {
    private java_util_concurrent_TimeUnit() {}
    public static long convert(TimeUnit self, Duration d) {
        return self.convert(d.toNanos(), TimeUnit.NANOSECONDS);
    }
}
