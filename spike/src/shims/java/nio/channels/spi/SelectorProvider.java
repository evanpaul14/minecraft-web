package java.nio.channels.spi;

public abstract class SelectorProvider {
    protected SelectorProvider() {}
    public static SelectorProvider provider() { throw new UnsupportedOperationException("NIO selectors are unavailable on the web"); }
}
