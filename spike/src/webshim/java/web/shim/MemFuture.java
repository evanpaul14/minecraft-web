package web.shim;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.util.concurrent.Future;
import io.netty.util.concurrent.GenericFutureListener;
import java.util.concurrent.TimeUnit;

/** An already-succeeded ChannelFuture for packet send listeners on in-memory connections (there is no Netty channel behind it). */
final class MemFuture implements ChannelFuture {
    static final MemFuture DONE = new MemFuture();

    private MemFuture() {}

    public Channel channel() { return null; }
    public boolean isVoid() { return false; }
    public ChannelFuture addListener(GenericFutureListener<? extends Future<? super Void>> l) { notifyNow(l); return this; }
    @SafeVarargs
    public final ChannelFuture addListeners(GenericFutureListener<? extends Future<? super Void>>... ls) { for (GenericFutureListener<? extends Future<? super Void>> l : ls) notifyNow(l); return this; }
    public ChannelFuture removeListener(GenericFutureListener<? extends Future<? super Void>> l) { return this; }
    @SafeVarargs
    public final ChannelFuture removeListeners(GenericFutureListener<? extends Future<? super Void>>... ls) { return this; }
    public ChannelFuture sync() { return this; }
    public ChannelFuture syncUninterruptibly() { return this; }
    public ChannelFuture await() { return this; }
    public ChannelFuture awaitUninterruptibly() { return this; }
    public boolean isSuccess() { return true; }
    public boolean isCancellable() { return false; }
    public Throwable cause() { return null; }
    public boolean await(long timeout, TimeUnit unit) { return true; }
    public boolean await(long timeoutMillis) { return true; }
    public boolean awaitUninterruptibly(long timeout, TimeUnit unit) { return true; }
    public boolean awaitUninterruptibly(long timeoutMillis) { return true; }
    public Void getNow() { return null; }
    public boolean cancel(boolean mayInterruptIfRunning) { return false; }
    public boolean isCancelled() { return false; }
    public boolean isDone() { return true; }
    public Void get() { return null; }
    public Void get(long timeout, TimeUnit unit) { return null; }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void notifyNow(GenericFutureListener l) {
        try { l.operationComplete(this); } catch (Exception e) { throw new RuntimeException(e); }
    }
}
