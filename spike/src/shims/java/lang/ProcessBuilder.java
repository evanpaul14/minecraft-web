package java.lang;

import java.io.IOException;
import java.util.List;

public final class ProcessBuilder {
    public ProcessBuilder(String... command) {}
    public ProcessBuilder(List<String> command) {}
    public ProcessBuilder redirectErrorStream(boolean b) { return this; }
    public Process start() throws IOException { throw new IOException("Cannot run a process on the web"); }
}
