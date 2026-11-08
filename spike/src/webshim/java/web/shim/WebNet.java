package web.shim;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.JSProperty;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * Java view of {@code globalThis.mcwebNet}, the message link between the page (client) and the server worker (see
 * harness/index.html and harness/server-worker.js). Both ends have the same API; messages arrive in order:
 * <ul>
 *   <li>{@code {t:'pkt', g, b}}: one encoded packet for connection generation g;</li>
 *   <li>{@code {t:'close', g}}: the peer closed connection g;</li>
 *   <li>{@code {t:'file', p, b}}: a world file (client to worker, before 'start');</li>
 *   <li>{@code {t:'ctl', j}}: a JSON control message (start/stop/status).</li>
 * </ul>
 */
public final class WebNet {
    private WebNet() {}

    public interface Msg extends JSObject {
        @JSProperty String getT();
        @JSProperty int getG();
        @JSProperty Int8Array getB();
        @JSProperty String getP();
        @JSProperty String getJ();
    }

    @JSBody(script = "return typeof mcwebNet !== 'undefined';") public static native boolean available();
    /** Next packet/close message, or null. */
    @JSBody(script = "return mcwebNet.pollPacket();") public static native Msg pollPacket();
    /** Next file/control message, or null. */
    @JSBody(script = "return mcwebNet.pollControl();") public static native Msg pollControl();
    @JSBody(params = {"g", "b"}, script = "mcwebNet.post({t:'pkt', g:g, b:b});") public static native void sendPacket(int g, Int8Array b);
    @JSBody(params = "g", script = "mcwebNet.post({t:'close', g:g});") public static native void sendClose(int g);
    @JSBody(params = {"p", "b"}, script = "mcwebNet.post({t:'file', p:p, b:b});") public static native void sendFile(String p, Int8Array b);
    @JSBody(params = "j", script = "mcwebNet.post({t:'ctl', j:j});") public static native void sendControl(String j);
}
