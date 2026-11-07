package java.lang;

import java.util.Optional;

public final class ModuleLayer {
    static final ModuleLayer EMPTY = new ModuleLayer();
    private ModuleLayer() {}
    public static ModuleLayer boot() { return EMPTY; }
    public Optional<Module> findModule(String name) { return Optional.empty(); }
}
