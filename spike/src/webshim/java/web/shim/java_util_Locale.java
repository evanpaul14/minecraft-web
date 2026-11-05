package web.shim;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;

/** TeaVM's Locale is language/country/variant only: no scripts or Unicode extensions. */
public final class java_util_Locale {
    private java_util_Locale() {}

    public static Locale forLanguageTag(String tag) {
        String[] p = tag.replace('_', '-').split("-");
        String lang = p.length > 0 && p[0].length() <= 3 && !p[0].equals("und") ? p[0] : "";
        String country = "";
        for (int i = 1; i < p.length; i++) {
            if ((p[i].length() == 2 && Character.isLetter(p[i].charAt(0))) || (p[i].length() == 3 && Character.isDigit(p[i].charAt(0)))) {
                country = p[i];
                break;
            }
        }
        return new Locale(lang, country);
    }

    public static String getISO3Country(Locale self) { return self.getCountry(); }
    public static String getScript(Locale self) { return ""; }
    public static String getExtension(Locale self, char key) { return null; }
    public static Set<Character> getExtensionKeys(Locale self) { return Collections.emptySet(); }
    public static Set<String> getUnicodeLocaleAttributes(Locale self) { return Collections.emptySet(); }
    public static Set<String> getUnicodeLocaleKeys(Locale self) { return Collections.emptySet(); }
    public static String getUnicodeLocaleType(Locale self, String key) { return null; }
}
