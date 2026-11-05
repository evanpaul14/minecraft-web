package java.lang;

/** Web shim: type only (no child processes). */
public abstract class Process {
    public abstract int waitFor() throws InterruptedException;
    public abstract int exitValue();
    public abstract void destroy();
    public abstract java.io.InputStream getInputStream();
    public abstract java.io.InputStream getErrorStream();
    public abstract java.io.OutputStream getOutputStream();
}
