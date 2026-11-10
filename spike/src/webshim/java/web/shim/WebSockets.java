package web.shim;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.JSProperty;
import org.teavm.jso.typedarrays.Int8Array;

/** Java view of {@code globalThis.mcwebSockets} (harness/sockets.js): TCP connections through the WebSocket relay. */
public final class WebSockets {
    private WebSockets() {}

    /** {@code {t:'open'}}, {@code {t:'data', b}} or {@code {t:'close', r}}. */
    public interface Event extends JSObject {
        @JSProperty String getT();
        @JSProperty Int8Array getB();
        @JSProperty String getR();
    }

    @JSBody(params = {"host", "port"}, script = "return mcwebSockets.open(host, port);")
    public static native int open(String host, int port);
    @JSBody(params = {"id", "b"}, script = "mcwebSockets.send(id, b);")
    public static native void send(int id, Int8Array b);
    @JSBody(params = "id", script = "return mcwebSockets.poll(id);")
    public static native Event poll(int id);
    @JSBody(params = "id", script = "mcwebSockets.close(id);")
    public static native void close(int id);
}
