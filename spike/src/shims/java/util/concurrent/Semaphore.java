package java.util.concurrent;

public class Semaphore implements java.io.Serializable {
    private int permits;

    public Semaphore(int permits) { this.permits = permits; }
    public Semaphore(int permits, boolean fair) { this.permits = permits; }

    public void acquire() throws InterruptedException { acquire(1); }
    public void acquireUninterruptibly() { acquire0(1); }
    public boolean tryAcquire() { return tryAcquire(1); }
    public boolean tryAcquire(long timeout, TimeUnit unit) throws InterruptedException { return tryAcquire(1); }
    public void release() { permits++; }

    public void acquire(int n) throws InterruptedException { acquire0(n); }
    public void acquireUninterruptibly(int n) { acquire0(n); }
    public boolean tryAcquire(int n) {
        if (permits < n) return false;
        permits -= n;
        return true;
    }
    public boolean tryAcquire(int n, long timeout, TimeUnit unit) throws InterruptedException { return tryAcquire(n); }
    public void release(int n) { permits += n; }
    public int availablePermits() { return permits; }
    public int drainPermits() { int p = permits; permits = 0; return p; }
    public boolean isFair() { return false; }

    private void acquire0(int n) {
        if (!tryAcquire(n)) throw new IllegalStateException("Semaphore.acquire() would block forever");
    }
}
