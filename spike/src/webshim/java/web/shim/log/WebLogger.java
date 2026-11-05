package web.shim.log;

import org.slf4j.Marker;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;

/** Prints to System.out / System.err (TeaVM routes these to the browser console). */
final class WebLogger extends LegacyAbstractLogger {
    private static final long serialVersionUID = 1L;

    WebLogger(String name) { this.name = name; }

    @Override public boolean isTraceEnabled() { return false; }
    @Override public boolean isDebugEnabled() { return false; }
    @Override public boolean isInfoEnabled() { return true; }
    @Override public boolean isWarnEnabled() { return true; }
    @Override public boolean isErrorEnabled() { return true; }

    @Override protected String getFullyQualifiedCallerName() { return null; }

    @Override
    protected void handleNormalizedLoggingCall(Level level, Marker marker, String msg, Object[] args, Throwable t) {
        String text = "[" + level + "] [" + name + "] " + MessageFormatter.basicArrayFormat(msg, args);
        if (level == Level.ERROR || level == Level.WARN) System.err.println(text); else System.out.println(text);
        if (t != null) t.printStackTrace();
    }
}
