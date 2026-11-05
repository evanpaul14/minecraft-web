package java.util.concurrent;

/** Web shim: await() on a latch that is not at zero cannot be satisfied by another thread, so it fails. */
public class CountDownLatch {
    private long count;

    public CountDownLatch(int count) {
        if (count < 0) throw new IllegalArgumentException("count < 0");
        this.count = count;
    }

    public void await() throws InterruptedException {
        if (count > 0) throw new IllegalStateException("CountDownLatch.await() would block forever");
    }

    public boolean await(long timeout, TimeUnit unit) throws InterruptedException { return count == 0; }
    public void countDown() { if (count > 0) count--; }
    public long getCount() { return count; }
    public String toString() { return super.toString() + "[Count = " + count + "]"; }
}
