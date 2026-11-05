package web.shim;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/**
 * LogUtils derives the logger name from the caller via StackWalker and reconfigures log4j-core;
 * neither exists here. All loggers share one name.
 */
public final class com_mojang_logging_LogUtils {
    private com_mojang_logging_LogUtils() {}

    public static Logger override_getLogger() { return LoggerFactory.getLogger("minecraft"); }
    public static void override_configureRootLoggingLevel(Level level) {}
    public static boolean override_isLoggerActive() { return true; }
}
