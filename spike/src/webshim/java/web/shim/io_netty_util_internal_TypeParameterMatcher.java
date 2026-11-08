package web.shim;

import io.netty.util.internal.TypeParameterMatcher;

/** TypeParameterMatcher.find resolves generics reflectively (SimpleChannelInboundHandler's constructor, i.e. Connection's); accept every message instead. */
public final class io_netty_util_internal_TypeParameterMatcher {
    private io_netty_util_internal_TypeParameterMatcher() {}

    public static TypeParameterMatcher override_find(Object object, Class<?> parametrizedSuperclass, String typeParamName) {
        return new io.netty.util.internal.NoOpTypeParameterMatcher();
    }
}
