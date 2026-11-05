package web.shim;

import java.nio.file.FileSystem;
import java.nio.file.PathMatcher;
import java.util.regex.Pattern;

public final class java_nio_file_FileSystem {
    private java_nio_file_FileSystem() {}

    /** "regex:" and "glob:" (with *, **, ?, [..], {a,b}) matched against Path.toString(). */
    public static PathMatcher getPathMatcher(FileSystem self, String syntaxAndPattern) {
        int colon = syntaxAndPattern.indexOf(':');
        if (colon <= 0) throw new IllegalArgumentException();
        String syntax = syntaxAndPattern.substring(0, colon);
        String pattern = syntaxAndPattern.substring(colon + 1);
        Pattern re;
        if (syntax.equalsIgnoreCase("regex")) re = Pattern.compile(pattern);
        else if (syntax.equalsIgnoreCase("glob")) re = Pattern.compile(globToRegex(pattern));
        else throw new UnsupportedOperationException("Syntax '" + syntax + "' not recognized");
        return path -> re.matcher(path.toString()).matches();
    }

    private static String globToRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        boolean inGroup = false;
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            switch (c) {
                case '*':
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') { sb.append(".*"); i++; } else sb.append("[^/]*");
                    break;
                case '?': sb.append("[^/]"); break;
                case '{': sb.append("(?:"); inGroup = true; break;
                case '}': sb.append(')'); inGroup = false; break;
                case ',': sb.append(inGroup ? "|" : ","); break;
                case '[': case ']': sb.append(c); break;
                case '.': case '(': case ')': case '+': case '|': case '^': case '$': case '\\':
                    sb.append('\\').append(c);
                    break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }
}
