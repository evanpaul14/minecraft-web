package java.util;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;

/** Web shim: whitespace-delimited tokens and lines only (no custom delimiters or regexes). */
public final class Scanner implements Iterator<String>, Closeable {
    private final BufferedReader in;
    private String line;       // remainder of the current line, or null
    private boolean eof;

    public Scanner(InputStream source) { this.in = new BufferedReader(new InputStreamReader(source)); }
    public Scanner(Readable source) {
        if (source instanceof java.io.Reader) this.in = new BufferedReader((java.io.Reader) source);
        else throw new UnsupportedOperationException("Scanner(Readable)");
    }
    public Scanner(String source) { this.in = new BufferedReader(new StringReader(source)); }

    private void fill() {
        while (line == null && !eof) {
            try {
                line = in.readLine();
            } catch (IOException e) {
                line = null;
            }
            if (line == null) eof = true;
        }
    }

    public boolean hasNextLine() { fill(); return line != null; }

    public String nextLine() {
        fill();
        if (line == null) throw new NoSuchElementException("No line found");
        String l = line;
        line = null;
        return l;
    }

    public boolean hasNext() {
        while (true) {
            fill();
            if (line == null) return false;
            if (!line.isBlank()) return true;
            line = null;
        }
    }

    public String next() {
        if (!hasNext()) throw new NoSuchElementException();
        String s = line.stripLeading();
        int i = 0;
        while (i < s.length() && !Character.isWhitespace(s.charAt(i))) i++;
        line = s.substring(i);
        return s.substring(0, i);
    }

    public boolean hasNextInt() {
        if (!hasNext()) return false;
        String s = line.stripLeading();
        int i = 0;
        while (i < s.length() && !Character.isWhitespace(s.charAt(i))) i++;
        try { Integer.parseInt(s.substring(0, i)); return true; } catch (NumberFormatException e) { return false; }
    }

    public int nextInt() {
        String t = next();
        try { return Integer.parseInt(t); } catch (NumberFormatException e) { throw new InputMismatchException(t); }
    }

    public long nextLong() {
        String t = next();
        try { return Long.parseLong(t); } catch (NumberFormatException e) { throw new InputMismatchException(t); }
    }

    public double nextDouble() {
        String t = next();
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { throw new InputMismatchException(t); }
    }

    public boolean nextBoolean() { return Boolean.parseBoolean(next()); }

    public void close() {
        try { in.close(); } catch (IOException ignored) {}
    }
}
