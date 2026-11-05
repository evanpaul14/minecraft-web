package web.build;

import org.teavm.vm.spi.TeaVMHost;
import org.teavm.vm.spi.TeaVMPlugin;

/**
 * Build-time plugin: redirects calls to JDK members that TeaVM's class library lacks
 * into static methods of classes in {@code web.shim} (see {@link RedirectTransformer}).
 */
public final class WebShimPlugin implements TeaVMPlugin {
    @Override
    public void install(TeaVMHost host) {
        host.add(new RedirectTransformer(host.getClassLoader()));
    }
}
