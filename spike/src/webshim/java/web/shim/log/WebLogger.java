package web.shim.log;

import java.io.PrintWriter;
import java.io.StringWriter;
import org.slf4j.Marker;
import org.teavm.jso.JSBody;
import org.slf4j.event.Level;
import org.slf4j.helpers.LegacyAbstractLogger;
import org.slf4j.helpers.MessageFormatter;

/** Writes straight to the JS console: the game replaces System.out/err with streams that log back through slf4j. */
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
        StringBuilder text = new StringBuilder("[").append(level).append("] [").append(name).append("] ")
            .append(MessageFormatter.basicArrayFormat(msg, args));
        if (t != null) {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            text.append('\n').append(sw);
        }
        console(level == Level.ERROR || level == Level.WARN, text.toString());
    }

    @JSBody(params = {"err", "text"}, script = "(err ? console.error : console.log)(text);")
    private static native void console(boolean err, String text);
}
