package web.shim;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFutureListener;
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

/**
 * A {@link Connection} without a Netty channel: packets are encoded with the protocols' own {@link StreamCodec}s (as the
 * vanilla pipeline's PacketEncoder/PacketDecoder do) and handed to a transport; inbound packets are queued by the transport
 * and decoded and handled when the owning side ticks, on its own thread, so handlers never need to hop threads.
 *
 * <p>Protocol switches follow the vanilla pipeline: after a terminal inbound packet decoding pauses until the listener calls
 * {@link #setupInboundProtocol}; bundles are split on send ({@link BundlerInfo#unbundlePacket}) and reassembled on receipt.
 * Subclasses supply the transport: {@link WorkerConnection} (page to server worker) and {@link SocketConnection} (TCP to a
 * multiplayer server through a WebSocket relay).
 */
public abstract class PacketConnection extends Connection {
    private final ArrayDeque<byte[]> pending = new ArrayDeque<>();
    private volatile boolean open = true;
    private DisconnectionDetails peerClosed;
    private PacketListener listener;
    private ProtocolInfo<?> inbound, outbound;
    private BundlerInfo.Bundler bundler;
    private DisconnectionDetails details;
    private boolean disconnectionDone;

    protected PacketConnection(PacketFlow receiving) {
        super(receiving);
    }

    /** Sends one encoded packet (packet id + body, as the codec wrote it). */
    protected abstract void transmit(byte[] packet);

    /** Moves whatever the transport received into {@link #receive} / {@link #receiveClose}; called at the start of each tick. */
    protected abstract void pollTransport();

    /** Called once when this side closes the connection. */
    protected abstract void closeTransport();

    /** A name for log lines. */
    protected abstract String tag();

    /** Queues one encoded packet for decoding on the next tick. */
    protected final void receive(byte[] packet) { pending.add(packet); }

    /** The peer closed; once every queued packet has been handled the connection reports this reason. */
    protected final void receiveClose(DisconnectionDetails why) { if (peerClosed == null) peerClosed = why; }

    @Override public boolean isConnected() { return open; }
    @Override public boolean isConnecting() { return false; }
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
        if (bundlerInfo != null) bundlerInfo.unbundlePacket(packet, p -> encodeAndTransmit(out, p));
        else encodeAndTransmit(out, packet);
        if (sendListener != null) {
            try { sendListener.operationComplete(MemFuture.DONE); } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void encodeAndTransmit(ProtocolInfo<?> out, Packet<?> packet) {
        ByteBuf buf = Unpooled.buffer(256);
        try {
            ((StreamCodec) out.codec()).encode(buf, packet);
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            transmit(bytes);
        } catch (RuntimeException e) {
            System.out.println("[" + tag() + "] failed to encode " + packet.type() + " in " + out.id() + ": " + e);
            throw e;
        } finally {
            buf.release();
        }
    }

    @Override
    public void tick() {
        pollTransport();
        drainInbound();
        PacketListener l = listener;
        if (l instanceof TickablePacketListener) ((TickablePacketListener) l).tick();
        if (!open && !disconnectionDone) handleDisconnection();
    }

    /** Decodes and handles queued packets until the queue is empty or a terminal packet pauses decoding. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void drainInbound() {
        while (open && inbound != null && !pending.isEmpty()) {
            byte[] queued = pending.poll();
            ProtocolInfo<?> in = inbound;
            Packet<?> packet;
            ByteBuf buf = null;
            try {
                // Unwrapped here, not when queued: compression starts with the packet after the one that enables it.
                buf = Unpooled.wrappedBuffer(unwrap(queued));
                packet = (Packet<?>) ((StreamCodec) in.codec()).decode(buf);
                if (buf.readableBytes() > 0)
                    throw new IllegalStateException(buf.readableBytes() + " extra bytes after " + packet.type());
            } catch (RuntimeException e) {
                System.out.println("[" + tag() + "] failed to decode a packet in " + in.id() + ": " + e);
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
            if (!beforeDeliver(packet)) return;
            deliver(packet);
        }
        if (open && peerClosed != null && pending.isEmpty()) {
            details = peerClosed;
            open = false;
        }
    }

    /** Turns a queued frame into packet bytes (the socket transport decompresses here). */
    protected byte[] unwrap(byte[] queued) { return queued; }

    /** Hook to intercept a decoded packet; false stops handling (the subclass disconnected). */
    protected boolean beforeDeliver(Packet<?> packet) { return true; }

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
            System.out.println("[" + tag() + "] received " + packet.getClass().getName() + " that couldn't be processed: " + e);
            disconnect(Component.translatable("multiplayer.disconnect.invalid_packet"));
        }
    }

    @Override public void disconnect(Component reason) { disconnect(new DisconnectionDetails(reason)); }

    @Override
    public void disconnect(DisconnectionDetails why) {
        if (!open) return;
        details = why;
        open = false;
        closeTransport();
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
