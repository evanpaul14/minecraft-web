package web.shim;

import java.time.Instant;
import java.util.Date;

public final class java_util_Date {
    private java_util_Date() {}
    public static Date from(Instant instant) { return new Date(instant.toEpochMilli()); }
    public static Instant toInstant(Date self) { return Instant.ofEpochMilli(self.getTime()); }
}
