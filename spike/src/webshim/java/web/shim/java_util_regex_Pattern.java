package web.shim;

import java.util.function.Predicate;
import java.util.regex.Pattern;

public final class java_util_regex_Pattern {
    private java_util_regex_Pattern() {}
    public static Predicate<String> asPredicate(Pattern self) { return s -> self.matcher(s).find(); }
    public static Predicate<String> asMatchPredicate(Pattern self) { return s -> self.matcher(s).matches(); }
}
