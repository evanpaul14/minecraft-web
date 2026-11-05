package java.util.concurrent.locks;

import java.util.concurrent.TimeUnit;

/** Web shim: single JS thread, so locking is a reentrancy counter. */
public class ReentrantLock implements Lock, java.io.Serializable {
    private int holds;

    public ReentrantLock() {}
    public ReentrantLock(boolean fair) {}

    public void lock() { holds++; }
    public void lockInterruptibly() { holds++; }
    public boolean tryLock() { holds++; return true; }
    public boolean tryLock(long time, TimeUnit unit) { holds++; return true; }
    public void unlock() {
        if (holds == 0) throw new IllegalMonitorStateException();
        holds--;
    }
    public Condition newCondition() { return new WebCondition(); }

    /** Waiting can never be satisfied on a single thread, so await fails loudly; signals are no-ops. */
    private static final class WebCondition implements Condition {
        public void await() { throw new IllegalStateException("Condition.await() would block forever"); }
        public void awaitUninterruptibly() { throw new IllegalStateException("Condition.await() would block forever"); }
        public long awaitNanos(long nanos) { return 0; }
        public boolean await(long time, TimeUnit unit) { return false; }
        public boolean awaitUntil(java.util.Date deadline) { return false; }
        public void signal() {}
        public void signalAll() {}
    }
    public boolean isLocked() { return holds > 0; }
    public boolean isHeldByCurrentThread() { return holds > 0; }
    public int getHoldCount() { return holds; }
}
