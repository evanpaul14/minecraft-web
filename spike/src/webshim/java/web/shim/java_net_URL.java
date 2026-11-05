package web.shim;

import java.io.IOException;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;

public final class java_net_URL {
    private java_net_URL() {}
    /** The browser picks the proxy; the argument is ignored. */
    public static URLConnection openConnection(URL self, Proxy proxy) throws IOException { return self.openConnection(); }
}
