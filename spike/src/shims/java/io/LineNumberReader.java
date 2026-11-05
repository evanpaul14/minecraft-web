package java.io;

public class LineNumberReader extends BufferedReader {
    private int lineNumber;

    public LineNumberReader(Reader in) { super(in); }
    public LineNumberReader(Reader in, int sz) { super(in, sz); }

    public void setLineNumber(int n) { lineNumber = n; }
    public int getLineNumber() { return lineNumber; }

    public String readLine() throws IOException {
        String s = super.readLine();
        if (s != null) lineNumber++;
        return s;
    }

    public int read() throws IOException {
        int c = super.read();
        if (c == '\n') lineNumber++;
        return c;
    }
}
