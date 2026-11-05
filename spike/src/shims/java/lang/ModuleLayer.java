package java.lang;

import java.util.Optional;

public final class ModuleLayer {
    private ModuleLayer() {}
    public Optional<Module> findModule(String name) { return Optional.empty(); }
}
