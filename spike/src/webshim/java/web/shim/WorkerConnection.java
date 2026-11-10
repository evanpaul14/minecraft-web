package web.shim;

import java.net.SocketAddress;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * One end of the client/server link between the page and the server worker. The two ends live in different wasm instances,
 * so packets are serialized (see {@link PacketConnection}; no framing, compression or encryption) and posted through
 * {@link WebNet}. Each link has a generation number so messages from an earlier world are dropped.
 */
public final class WorkerConnection extends PacketConnection {
    private static final SocketAddress ADDRESS = new SocketAddress() { @Override public String toString() { return "worker"; } };

    private final int gen;
    private final boolean memory;

    /**
     * @param memory what {@link #isMemoryConnection()} answers. The server end says true, so login skips encryption and
     *               compression; the client end says false, so the client takes its ordinary remote-server paths.
     */
    public WorkerConnection(PacketFlow receiving, int gen, boolean memory) {
        super(receiving);
        this.gen = gen;
        this.memory = memory;
    }

    public int generation() { return gen; }

    @Override public boolean isMemoryConnection() { return memory; }
    @Override public SocketAddress getRemoteAddress() { return ADDRESS; }
    @Override public String getLoggableAddress(boolean logIps) { return "worker"; }
    @Override protected String tag() { return "worker-conn"; }

    @Override protected void transmit(byte[] packet) { WebNet.sendPacket(gen, Int8Array.copyFromJavaArray(packet)); }

    /** The live link of this wasm instance (one player: the client has one connection, the worker serves one). */
    private static WorkerConnection current;

    /** Makes this the connection that receives this instance's packet messages; messages for other generations are dropped. */
    public void activate() { current = this; }

    /** Moves every queued packet/close message from the JS link into the live connection's queue. */
    static void pump() {
        for (WebNet.Msg m = WebNet.pollPacket(); m != null; m = WebNet.pollPacket()) {
            WorkerConnection c = current;
            if (c == null || m.getG() != c.gen) continue;
            if ("close".equals(m.getT())) c.receiveClose(new DisconnectionDetails(Component.translatable("disconnect.endOfStream")));
            else c.receive(m.getB().copyToJavaArray());
        }
    }

    @Override protected void pollTransport() { pump(); }

    @Override
    protected void closeTransport() {
        WebNet.sendClose(gen);
        // Leaving the world on the page ends the singleplayer session: the worker saves and stops its server.
        if (getReceiving() == PacketFlow.CLIENTBOUND) ServerLink.sendStop();
    }
}
