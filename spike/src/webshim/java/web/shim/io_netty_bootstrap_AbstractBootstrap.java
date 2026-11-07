package web.shim;

import io.netty.bootstrap.AbstractBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFactory;
import io.netty.channel.ReflectiveChannelFactory;
import io.netty.channel.local.LocalChannel;
import io.netty.channel.local.LocalServerChannel;

/**
 * Netty's ReflectiveChannelFactory needs Class.getConstructor(), which the WasmGC build does not keep. The in-memory
 * (integrated server) connection only uses the two local channel classes, so construct those directly.
 */
public final class io_netty_bootstrap_AbstractBootstrap {
    private io_netty_bootstrap_AbstractBootstrap() {}

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static AbstractBootstrap override_channel(AbstractBootstrap self, Class cls) {
        if (cls == null) throw new NullPointerException("channelClass");
        ChannelFactory<Channel> factory;
        if (cls == LocalServerChannel.class) factory = new ChannelFactory<Channel>() { public Channel newChannel() { return new LocalServerChannel(); } };
        else if (cls == LocalChannel.class) factory = new ChannelFactory<Channel>() { public Channel newChannel() { return new LocalChannel(); } };
        else factory = new ReflectiveChannelFactory(cls);
        return self.channelFactory(factory);
    }
}
