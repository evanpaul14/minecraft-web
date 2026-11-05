package java.util.concurrent.locks;

/** Web shim: single thread. Stamps are never invalidated, so optimistic reads always validate. */
public class StampedLock implements java.io.Serializable {
    private long stamp = 256;
    public StampedLock() {}
    public long writeLock() { return ++stamp; }
    public long tryWriteLock() { return ++stamp; }
    public long readLock() { return ++stamp; }
    public long tryReadLock() { return ++stamp; }
    public long tryOptimisticRead() { return stamp; }
    public boolean validate(long s) { return true; }
    public void unlockWrite(long s) {}
    public void unlockRead(long s) {}
    public void unlock(long s) {}
    public long tryConvertToWriteLock(long s) { return s; }
    public long tryConvertToReadLock(long s) { return s; }
    public long tryConvertToOptimisticRead(long s) { return s; }
    public boolean isWriteLocked() { return false; }
    public boolean isReadLocked() { return false; }
}
