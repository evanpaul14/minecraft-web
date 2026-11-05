package web.shim;

import java.util.Locale;

/** No ResourceBundle support: report the message key and arguments instead of the localized text. */
public final class joptsimple_internal_Messages {
    private joptsimple_internal_Messages() {}

    public static String override_message(Locale locale, String bundleName, Class<?> type, String key, Object[] args) {
        StringBuilder sb = new StringBuilder(key);
        for (Object a : args) sb.append(" [").append(a).append(']');
        return sb.toString();
    }
}
