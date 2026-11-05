package web.shim;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class java_io_File {
    private java_io_File() {}
    public static Path toPath(File self) { return Paths.get(self.getPath()); }
    public static boolean canExecute(File self) { return false; }
}
