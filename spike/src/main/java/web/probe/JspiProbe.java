package web.probe;

/**
 * Fiber semantics and cost, for A/B between TeaVM's coroutine transformation and JSPI stacks (the default; -Pcoroutines for the other).
 * Build: gradle --no-daemon generateWasmGC -Pprobe=web.probe.JspiProbe [-Pcoroutines]; run: node harness/run-probe.cjs.
 * Prints "JSPIPROBE <name> <result>" lines and "JSPIPROBE done failures=<n>" at the end.
 */
public final class JspiProbe {
    static int failures;
    static final Object lock = new Object();
    static volatile int stage;
    static int sink;
    static volatile boolean caught;

    static void report(String name, Object value) { System.out.println("JSPIPROBE " + name + " " + value); }
    static void fail(String what) { failures++; report("FAIL", what); }

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        Thread.sleep(20);
        report("sleep20", (System.currentTimeMillis() - t0) + " ms");

        // Threads with interleaved sleeps; join waits on the thread's monitor.
        StringBuffer order = new StringBuffer();
        java.util.List<Thread> ts = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            final int id = i;
            Thread t = new Thread(() -> {
                for (int k = 0; k < 3; k++) {
                    try { Thread.sleep(5 + id * 3); } catch (InterruptedException e) { fail("interrupted " + id); }
                    order.append(id);
                }
            });
            ts.add(t);
            t.start();
        }
        for (Thread t : ts) t.join();
        report("threads", order.length() == 9 ? "ok " + order : "BAD " + order);
        if (order.length() != 9) fail("threads");

        // wait/notify ping-pong: each round trip is two suspensions and two resumptions.
        final int rounds = 2000;
        Thread pong = new Thread(() -> {
            synchronized (lock) {
                for (int i = 0; i < rounds; i++) {
                    while (stage != 1) { try { lock.wait(); } catch (InterruptedException e) { return; } }
                    stage = 0;
                    lock.notifyAll();
                }
            }
        });
        pong.start();
        long p0 = System.nanoTime();
        synchronized (lock) {
            for (int i = 0; i < rounds; i++) {
                stage = 1;
                lock.notifyAll();
                while (stage != 0) lock.wait();
            }
        }
        report("pingpong", rounds + " round trips " + (System.nanoTime() - p0) / 1000 / rounds + " us each");

        // Contended monitor: the second thread blocks in monitorenter until the holder leaves.
        StringBuffer mon = new StringBuffer();
        Thread holder = new Thread(() -> { synchronized (lock) { mon.append('a'); try { Thread.sleep(30); } catch (InterruptedException e) { } mon.append('b'); } });
        holder.start();
        Thread.sleep(5);
        synchronized (lock) { mon.append('c'); }
        holder.join();
        report("monitor", mon.toString().equals("abc") ? "ok" : "BAD " + mon);
        if (!mon.toString().equals("abc")) fail("monitor");

        // An exception delivered through a suspension (AsyncCallback.error path).
        Thread sleeper = new Thread(() -> { try { Thread.sleep(10_000); } catch (InterruptedException e) { caught = true; } });
        sleeper.start();
        Thread.sleep(10);
        long i0 = System.currentTimeMillis();
        sleeper.interrupt();
        sleeper.join();
        report("interrupt", caught ? "ok " + (System.currentTimeMillis() - i0) + " ms" : "BAD");
        if (!caught) fail("interrupt");

        // Cost of code that may suspend but does not: in coroutine builds fibAsync is transformed (it can reach
        // Thread.sleep), fibSync is not. Under JSPI both should run at the same speed.
        for (int rep = 0; rep < 2; rep++) {
            long a = System.nanoTime(); sink += fibSync(30); long b = System.nanoTime(); sink += fibAsync(30); long c = System.nanoTime();
            report("fib30", "sync " + (b - a) / 1_000_000 + " ms, may-suspend " + (c - b) / 1_000_000 + " ms");
        }

        // Stack depth inside a suspended fiber: recurse, sleep at the bottom, unwind.
        for (int depth = 1_000; depth <= 256_000; depth *= 4) {
            report("depth-try", depth);
            int got = deep(depth);
            report("depth", depth + (got == depth ? " ok" : " BAD " + got));
            if (got != depth) fail("depth " + depth);
        }

        report("done", "failures=" + failures + " sink=" + sink);
    }

    static int fibSync(int n) { return n < 2 ? n : fibSync(n - 1) + fibSync(n - 2); }

    static int fibAsync(int n) {
        if (n < 2) {
            if (n < 0) { try { Thread.sleep(1); } catch (InterruptedException e) { } }
            return n;
        }
        return fibAsync(n - 1) + fibAsync(n - 2);
    }

    static int deep(int n) {
        if (n == 0) {
            try { Thread.sleep(1); } catch (InterruptedException e) { }
            return 0;
        }
        return deep(n - 1) + 1;
    }
}
