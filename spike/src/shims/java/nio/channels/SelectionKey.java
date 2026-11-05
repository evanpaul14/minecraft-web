package java.nio.channels;

public abstract class SelectionKey {
    public static final int OP_READ = 1, OP_WRITE = 4, OP_CONNECT = 8, OP_ACCEPT = 16;
    protected SelectionKey() {}
    public abstract void cancel();
    public abstract boolean isValid();
    public abstract int interestOps();
    public abstract SelectionKey interestOps(int ops);
    public abstract int readyOps();
    public final Object attachment() { return null; }
}
