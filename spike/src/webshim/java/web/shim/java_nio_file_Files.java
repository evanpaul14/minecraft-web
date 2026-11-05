package web.shim;

import java.io.IOException;
import java.nio.file.Path;

public final class java_nio_file_Files {
    private java_nio_file_Files() {}
    public static Object getFileStore(Path path) throws IOException { throw new IOException("no file stores on the web"); }
    public static String probeContentType(Path path) { return null; }
}
