package java.util.concurrent.locks;

import java.util.concurrent.TimeUnit;

public class ReentrantReadWriteLock implements ReadWriteLock, java.io.Serializable {
    private final ReadLock readerLock = new ReadLock(this);
    private final WriteLock writerLock = new WriteLock(this);
    int readers;
    int writers;

    public ReentrantReadWriteLock() {}
    public ReentrantReadWriteLock(boolean fair) {}

    public ReadLock readLock() { return readerLock; }
    public WriteLock writeLock() { return writerLock; }

    public final boolean isFair() { return false; }
    public int getReadLockCount() { return readers; }
    public boolean isWriteLocked() { return writers > 0; }
    public boolean isWriteLockedByCurrentThread() { return writers > 0; }
    public int getWriteHoldCount() { return writers; }
    public int getReadHoldCount() { return readers; }

    public static class ReadLock implements Lock, java.io.Serializable {
        private final ReentrantReadWriteLock rw;
        protected ReadLock(ReentrantReadWriteLock lock) { rw = lock; }
        public void lock() { rw.readers++; }
        public void lockInterruptibly() { rw.readers++; }
        public boolean tryLock() { rw.readers++; return true; }
        public boolean tryLock(long time, TimeUnit unit) { rw.readers++; return true; }
        public void unlock() {
            if (rw.readers == 0) throw new IllegalMonitorStateException();
            rw.readers--;
        }
        public Condition newCondition() { throw new UnsupportedOperationException(); }
    }

    public static class WriteLock implements Lock, java.io.Serializable {
        private final ReentrantReadWriteLock rw;
        protected WriteLock(ReentrantReadWriteLock lock) { rw = lock; }
        public void lock() { rw.writers++; }
        public void lockInterruptibly() { rw.writers++; }
        public boolean tryLock() { rw.writers++; return true; }
        public boolean tryLock(long time, TimeUnit unit) { rw.writers++; return true; }
        public void unlock() {
            if (rw.writers == 0) throw new IllegalMonitorStateException();
            rw.writers--;
        }
        public boolean isHeldByCurrentThread() { return rw.writers > 0; }
        public int getHoldCount() { return rw.writers; }
        public Condition newCondition() { throw new UnsupportedOperationException(); }
    }
}
