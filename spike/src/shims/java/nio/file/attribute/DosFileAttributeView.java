package java.nio.file.attribute;

import java.io.IOException;

public interface DosFileAttributeView extends BasicFileAttributeView {
    void setReadOnly(boolean value) throws IOException;
    void setHidden(boolean value) throws IOException;
}
