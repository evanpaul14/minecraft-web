package web.shim;

import io.netty.bootstrap.AbstractBootstrap;

/** Call sites bind to the static receiver type, so the override is registered for each concrete bootstrap class. */
public final class io_netty_bootstrap_ServerBootstrap {
    private io_netty_bootstrap_ServerBootstrap() {}

    @SuppressWarnings("rawtypes")
    public static AbstractBootstrap override_channel(Object self, Class cls) {
        return io_netty_bootstrap_AbstractBootstrap.override_channel((AbstractBootstrap) self, cls);
    }
}
