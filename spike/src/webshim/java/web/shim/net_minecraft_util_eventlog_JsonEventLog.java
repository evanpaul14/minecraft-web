package web.shim;

import com.mojang.serialization.Codec;
import java.nio.file.Path;
import net.minecraft.util.eventlog.JsonEventLog;

/** The download-queue event log is diagnostic only; on the web it has no file channel, so it discards writes. */
public final class net_minecraft_util_eventlog_JsonEventLog {
    private net_minecraft_util_eventlog_JsonEventLog() {}

    public static JsonEventLog override_open(Codec codec, Path path) { return new JsonEventLog(codec, null); }
    public static void override_write(JsonEventLog self, Object value) {}
    public static void override_close(JsonEventLog self) {}
}
