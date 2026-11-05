package web.shim;

import java.nio.file.Path;

public final class java_nio_file_Path {
    private java_nio_file_Path() {}

    public static Path resolve(Path self, String first, String[] more) {
        Path p = self.resolve(first);
        for (String m : more) p = p.resolve(m);
        return p;
    }
}
