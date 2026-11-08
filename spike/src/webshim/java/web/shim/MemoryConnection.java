package web.shim;

import io.netty.channel.ChannelFutureListener;
import java.net.SocketAddress;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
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
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.handshake.ClientIntent;
import net.minecraft.network.protocol.handshake.ClientIntentionPacket;
import net.minecraft.network.protocol.login.ClientLoginPacketListener;
import net.minecraft.network.protocol.login.LoginProtocols;
import net.minecraft.network.protocol.status.ClientStatusPacketListener;
import net.minecraft.network.protocol.status.StatusProtocols;
import net.minecraft.server.RunningOnDifferentThreadException;

/**
 * A client or server end of the integrated server's in-memory connection, with no Netty channel behind it: packets go
 * straight into the peer's inbox and are handled when the peer ticks. Packets are passed as objects (no serialization),
 * so the two sides must not mutate a packet after sending it. Only the public entry points of Connection are
 * overridden; the Netty-based internals of the superclass are never reached.
 */
public final class MemoryConnection extends Connection {
    private static final SocketAddress ADDRESS = new SocketAddress() { @Override public String toString() { return "local:memory"; } };

    private MemoryConnection peer;
    private final ConcurrentLinkedQueue<Packet<?>> inbox = new ConcurrentLinkedQueue<>();
    private volatile boolean open = true;
    private PacketListener listener;
    private DisconnectionDetails details;
    private boolean disconnectionDone;

    public MemoryConnection(PacketFlow receiving) { super(receiving); }

    public static void link(MemoryConnection a, MemoryConnection b) { a.peer = b; b.peer = a; }

    @Override public boolean isMemoryConnection() { return true; }
    @Override public boolean isConnected() { return open; }
    @Override public boolean isConnecting() { return false; }
    @Override public SocketAddress getRemoteAddress() { return ADDRESS; }
    @Override public String getLoggableAddress(boolean logIps) { return "local"; }
    @Override public PacketListener getPacketListener() { return listener != null ? listener : super.getPacketListener(); }
    @Override public DisconnectionDetails getDisconnectionDetails() { return details; }

    @Override
    public <T extends PacketListener> void setupInboundProtocol(ProtocolInfo<T> info, T newListener) {
        if (info.flow() != getReceiving()) throw new IllegalStateException("Invalid inbound protocol: " + info.id());
        listener = newListener;
    }

    @Override public void setupOutboundProtocol(ProtocolInfo<?> info) {
        if (info.flow() != getSending()) throw new IllegalStateException("Invalid outbound protocol: " + info.id());
    }

    // The superclass versions end in a private sendPacket that needs the Netty channel, so redo them on top of our own send().
    private <S extends ServerboundPacketListener, C extends ClientboundPacketListener> void initiate(
            String host, int port, ProtocolInfo<S> outbound, ProtocolInfo<C> inbound, C inboundListener, ClientIntent intent) {
        setupInboundProtocol(inbound, inboundListener);
        send(new ClientIntentionPacket(SharedConstants.getCurrentVersion().protocolVersion(), host, port, intent));
        setupOutboundProtocol(outbound);
    }

    @Override public void initiateServerboundStatusConnection(String host, int port, ClientStatusPacketListener l) {
        initiate(host, port, StatusProtocols.SERVERBOUND, StatusProtocols.CLIENTBOUND, l, ClientIntent.STATUS);
    }

    @Override public void initiateServerboundPlayConnection(String host, int port, ClientLoginPacketListener l) {
        initiate(host, port, LoginProtocols.SERVERBOUND, LoginProtocols.CLIENTBOUND, l, ClientIntent.LOGIN);
    }

    @Override
    public <S extends ServerboundPacketListener, C extends ClientboundPacketListener> void initiateServerboundPlayConnection(
            String host, int port, ProtocolInfo<S> outbound, ProtocolInfo<C> inbound, C l, boolean transfer) {
        initiate(host, port, outbound, inbound, l, transfer ? ClientIntent.TRANSFER : ClientIntent.LOGIN);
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
        if (open && peer != null && peer.open) peer.inbox.add(packet);
        if (sendListener != null) {
            try { sendListener.operationComplete(MemFuture.DONE); } catch (Exception e) { throw new RuntimeException(e); }
        }
    }

    @Override
    public void tick() {
        for (Packet<?> p = inbox.poll(); p != null; p = inbox.poll()) deliver(p);
        PacketListener l = getPacketListener();
        if (l instanceof TickablePacketListener) ((TickablePacketListener) l).tick();
        if (!open && !disconnectionDone) handleDisconnection();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void deliver(Packet<?> packet) {
        PacketListener l = getPacketListener();
        if (l == null) throw new IllegalStateException("Received a packet before the packet listener was initialized");
        if (!l.shouldHandleMessage(packet)) return;
        try {
            ((Packet) packet).handle(l);
        } catch (RunningOnDifferentThreadException e) {
            // handled on the owning thread
        } catch (RejectedExecutionException e) {
            disconnect(Component.translatable("multiplayer.disconnect.server_shutdown"));
        } catch (Throwable t) {
            System.out.println("[memconn] failed to handle " + packet.getClass().getName() + ": " + t);
            disconnect(Component.translatable("multiplayer.disconnect.invalid_packet"));
        }
    }

    @Override public void disconnect(Component reason) { disconnect(new DisconnectionDetails(reason)); }

    @Override
    public void disconnect(DisconnectionDetails why) {
        if (!open) return;
        details = why;
        open = false;
        if (peer != null) peer.open = false;
    }

    @Override
    public void handleDisconnection() {
        if (open || disconnectionDone) return;
        disconnectionDone = true;
        PacketListener l = getPacketListener();
        if (l != null) {
            DisconnectionDetails d = details != null ? details : new DisconnectionDetails(Component.translatable("multiplayer.disconnect.generic"));
            l.onDisconnect(d);
        }
    }
}
