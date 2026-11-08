package web.shim;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
import java.net.SocketAddress;
import java.util.ArrayDeque;
import java.util.function.Consumer;
import javax.crypto.Cipher;
import net.minecraft.SharedConstants;
import net.minecraft.network.ClientboundPacketListener;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.ProtocolInfo;
import net.minecraft.network.ServerboundPacketListener;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.BundlerInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.handshake.ClientIntent;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.handshake.HandshakeProtocols;
import net.minecraft.network.protocol.login.ClientLoginPacketListener;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.network.protocol.status.ClientStatusPacketListener;
import net.minecraft.network.protocol.status.StatusProtocols;
import net.minecraft.server.RunningOnDifferentThreadException;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * One end of the client/server link between the page and the server worker. The two ends live in different wasm instances,
 * so packets are serialized with the game's own protocol codecs (as the Netty pipeline would, minus framing, compression and
 * encryption) and posted through {@link WebNet}. Inbound messages are decoded and handled when the owning side ticks, on its
 * own thread, so handlers never need to hop threads.
 *
 * <p>Protocol switches follow the vanilla pipeline: after a terminal inbound packet decoding pauses until the listener calls
 * {@link #setupInboundProtocol}; bundles are split on send ({@link BundlerInfo#unbundlePacket}) and reassembled on receipt.
 * Each link has a generation number so messages from an earlier world are dropped.
 */
public final class WorkerConnection extends Connection {
    private static final SocketAddress ADDRESS = new SocketAddress() { @Override public String toString() { return "worker"; } };

    private final int gen;
    private final boolean memory;
    private final ArrayDeque<byte[]> pending = new ArrayDeque<>();
    private volatile boolean open = true;
    private boolean peerClosed;
    private PacketListener listener;
    private ProtocolInfo<?> inbound, outbound;
    private BundlerInfo.Bundler bundler;
    private DisconnectionDetails details;
    private boolean disconnectionDone;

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
    @Override public boolean isConnected() { return open; }
    @Override public boolean isConnecting() { return false; }
    @Override public SocketAddress getRemoteAddress() { return ADDRESS; }
    @Override public String getLoggableAddress(boolean logIps) { return "worker"; }
    @Override public PacketListener getPacketListener() { return listener; }
    @Override public DisconnectionDetails getDisconnectionDetails() { return details; }

    @Override
    public void setListenerForServerboundHandshake(PacketListener l) {
        if (listener != null) throw new IllegalStateException("Listener already set");
        listener = l;
        inbound = HandshakeProtocols.SERVERBOUND;
    }

    @Override
    public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> info, T newListener) {
        if (info.flow() != getReceiving()) throw new IllegalStateException("Invalid inbound protocol: " + info.id());
        if (newListener.flow() != getReceiving() || newListener.protocol() != info.id())
            throw new IllegalStateException("Listener " + newListener.protocol() + " does not match protocol " + info.id());
        listener = newListener;
        inbound = info;
        bundler = null;
    }

    @Override
    public void setupOutboundProtocol(ProtocolInfo<?> info) {
        if (info.flow() != getSending()) throw new IllegalStateException("Invalid outbound protocol: " + info.id());
        outbound = info;
    }

    // The superclass versions go through Netty pipeline configuration; redo them with plain fields.
    private <S extends ServerboundPacketListener, C extends ClientboundPacketListener> void initiate(
            String host, int port, ProtocolInfo<S> out, ProtocolInfo<C> in, C inboundListener, ClientIntent intent) {
        if (out.id() != in.id()) throw new IllegalStateException("Mismatched initial protocols");
        setupInboundProtocol(in, inboundListener);
        outbound = HandshakeProtocols.SERVERBOUND;
        send(new ClientIntentionPacket(SharedConstants.getCurrentVersion().protocolVersion(), host, port, intent));
        setupOutboundProtocol(out);
    }

    @Override public void initiateServerboundStatusConnection(String host, int port, ClientStatusPacketListener l) {
        initiate(host, port, StatusProtocols.SERVERBOUND, StatusProtocols.CLIENTBOUND, l, ClientIntent.STATUS);
    }

    @Override public void initiateServerboundPlayConnection(String host, int port, ClientLoginPacketListener l) {
        initiate(host, port, LoginProtocols.SERVERBOUND, LoginProtocols.CLIENTBOUND, l, ClientIntent.LOGIN);
    }

    @Override
    public <S extends ServerboundPacketListener, C extends ClientboundPacketListener> void initiateServerboundPlayConnection(
            String host, int port, ProtocolInfo<S> out, ProtocolInfo<C> in, C l, boolean transfer) {
        initiate(host, port, out, in, l, transfer ? ClientIntent.TRANSFER : ClientIntent.LOGIN);
    }

    @Override public void runOnceConnected(Consumer<Connection> action) { action.accept(this); }
    @Override public void setReadOnly() { }
    @Override public void setupCompression(int threshold, boolean validateDecompressed) { }
    @Override public void setEncryptionKey(Cipher decrypt, Cipher encrypt) { }
    @Override public void flushChannel() { }

    @Override public void send(Packet<?> packet) { send(packet, null, true); }
    @Override public void send(Packet<?> packet, ChannelFutureListener sendListener) { send(packet, sendListener, true); }

    @Override
    public void send(Packet<?> packet, ChannelFutureListener sendListener, boolean flush) {
        if (!open) return;
        ProtocolInfo<?> out = outbound;
        if (out == null) throw new IllegalStateException("No outbound protocol for " + packet.type());
        BundlerInfo bundlerInfo = out.bundlerInfo();
        if (bundlerInfo != null) bundlerInfo.unbundlePacket(packet, p -> encodeAndPost(out, p));
        else encodeAndPost(out, packet);
        if (sendListener != null) {
            try { sendListener.operationComplete(MemFuture.DONE); } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void encodeAndPost(ProtocolInfo<?> out, Packet<?> packet) {
        ByteBuf buf = Unpooled.buffer(256);
        try {
            ((StreamCodec) out.codec()).encode(buf, packet);
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            WebNet.sendPacket(gen, Int8Array.copyFromJavaArray(bytes));
        } catch (RuntimeException e) {
            System.out.println("[worker-conn] failed to encode " + packet.type() + " in " + out.id() + ": " + e);
            throw e;
        } finally {
            buf.release();
        }
    }

    /** The live link of this wasm instance (one player: the client has one connection, the worker serves one). */
    private static WorkerConnection current;

    /** Makes this the connection that receives this instance's packet messages; messages for other generations are dropped. */
    public void activate() { current = this; }

    /** Moves every queued packet/close message from the JS link into the live connection's queue. */
    static void pump() {
        for (WebNet.Msg m = WebNet.pollPacket(); m != null; m = WebNet.pollPacket()) {
            WorkerConnection c = current;
            if (c == null || m.getG() != c.gen) continue;
            if ("close".equals(m.getT())) c.peerClosed = true;
            else c.pending.add(m.getB().copyToJavaArray());
        }
    }

    @Override
    public void tick() {
        pump();
        drainInbound();
        PacketListener l = listener;
        if (l instanceof TickablePacketListener) ((TickablePacketListener) l).tick();
        if (!open && !disconnectionDone) handleDisconnection();
    }

    /** Decodes and handles queued packets until the queue is empty or a terminal packet pauses decoding. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void drainInbound() {
        while (open && inbound != null && !pending.isEmpty()) {
            byte[] bytes = pending.poll();
            ProtocolInfo<?> in = inbound;
            Packet<?> packet;
            ByteBuf buf = Unpooled.wrappedBuffer(bytes);
            try {
                packet = (Packet<?>) ((StreamCodec) in.codec()).decode(buf);
                if (buf.readableBytes() > 0)
                    throw new IllegalStateException(buf.readableBytes() + " extra bytes after " + packet.type());
            } catch (RuntimeException e) {
                System.out.println("[worker-conn] failed to decode a packet in " + in.id() + ": " + e);
                disconnect(Component.translatable("disconnect.genericReason", "Internal Exception: " + e));
                return;
            }
            BundlerInfo bundlerInfo = in.bundlerInfo();
            if (bundler != null) {
                Packet<?> bundle = bundler.addPacket(packet);
                if (bundle == null) continue;
                bundler = null;
                packet = bundle;
            } else if (bundlerInfo != null) {
                BundlerInfo.Bundler started = bundlerInfo.startPacketBundling(packet);
                if (started != null) { bundler = started; continue; }
            }
            // As in the Netty pipeline, a terminal packet removes the decoder until the listener installs the next protocol.
            if (packet.isTerminal()) inbound = null;
            deliver(packet);
        }
        if (open && peerClosed && pending.isEmpty()) {
            details = new DisconnectionDetails(Component.translatable("disconnect.endOfStream"));
            open = false;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void deliver(Packet<?> packet) {
        PacketListener l = listener;
        if (l == null) throw new IllegalStateException("Received a packet before the packet listener was initialized");
        if (!l.shouldHandleMessage(packet)) return;
        try {
            ((Packet) packet).handle(l);
        } catch (RunningOnDifferentThreadException e) {
            // re-queued on the owning thread by PacketUtils
        } catch (java.util.concurrent.RejectedExecutionException e) {
            disconnect(Component.translatable("multiplayer.disconnect.server_shutdown"));
        } catch (ClassCastException e) {
            System.out.println("[worker-conn] received " + packet.getClass().getName() + " that couldn't be processed: " + e);
            disconnect(Component.translatable("multiplayer.disconnect.invalid_packet"));
        }
    }

    @Override public void disconnect(Component reason) { disconnect(new DisconnectionDetails(reason)); }

    @Override
    public void disconnect(DisconnectionDetails why) {
        if (!open) return;
        details = why;
        open = false;
        WebNet.sendClose(gen);
        // Leaving the world on the page ends the singleplayer session: the worker saves and stops its server.
        if (getReceiving() == PacketFlow.CLIENTBOUND) WebNet.sendControl("{\"type\":\"stop\"}");
    }

    @Override
    public void handleDisconnection() {
        if (open || disconnectionDone) return;
        disconnectionDone = true;
        PacketListener l = listener;
        if (l != null) {
            DisconnectionDetails d = details != null ? details : new DisconnectionDetails(Component.translatable("multiplayer.disconnect.generic"));
            l.onDisconnect(d);
        }
    }
}
