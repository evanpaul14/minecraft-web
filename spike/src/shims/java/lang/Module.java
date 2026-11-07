package java.lang;

/** Web shim: one unnamed module, no layers. */
public final class Module {
    static final Module UNNAMED = new Module();
    private Module() {}
    public boolean isNamed() { return false; }
    public String getName() { return null; }
    public ModuleLayer getLayer() { return ModuleLayer.EMPTY; }
    public ClassLoader getClassLoader() { return null; }
    public String toString() { return "unnamed module"; }
    public static Module unnamed() { return UNNAMED; }
}
