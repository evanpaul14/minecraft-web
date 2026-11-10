package web.shim;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.crypto.Cipher;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * A client connection to a multiplayer server: TCP carried over a WebSocket to the relay in tools/ws-proxy.cjs (see
 * harness/sockets.js and {@link WebSockets}). Implements what the vanilla Netty pipeline adds around the packet codecs:
 * VarInt length framing (Varint21FrameDecoder / Varint21LengthFieldPrepender) and zlib compression (CompressionDecoder /
 * CompressionEncoder) and AES/CFB8 encryption once the login handshake turns it on (CipherDecoder / CipherEncoder, ciphers from
 * {@code Crypt.getCipher}, see the javax.crypto shims). Online-mode servers also need a session join with a signed-in account,
 * which vanilla's handshake listener does through authlib (HTTP through the relay); without one the server refuses the login.
 *
 * <p>Created for every {@code new Connection(flow)} outside the integrated-server paths (ConnectScreen, the server list pinger)
 * by {@link net_minecraft_network_Connection#override__new}; {@code Connection.connect} then opens the socket. Sends before the
 * socket is open are queued by the page.
 */
public final class SocketConnection extends PacketConnection {
    private static final int MAX_FRAME = 2097151; // 3-byte VarInt, as Varint21FrameDecoder
    private static final int MAX_UNCOMPRESSED = 8388608; // CompressionDecoder.MAXIMUM_UNCOMPRESSED_LENGTH

    private int socket = -1;
    private InetSocketAddress address;
    private boolean connected;
    private int threshold = -1;
    private boolean validateDecompressed;
    private Inflater inflater;
    private Deflater deflater;
    private Cipher decrypt, encrypt;
    private byte[] acc = new byte[0];
    private int accLen;
    private long bytesIn, bytesOut, packetsIn, packetsOut;

    public SocketConnection(PacketFlow receiving) {
        super(receiving);
    }

    /** Opens the socket to the server (Connection.connect / connectToServer). */
    public void open(InetSocketAddress address) {
        if (socket >= 0) throw new IllegalStateException("Already connected");
        this.address = address;
        socket = WebSockets.open(address.getHostString(), address.getPort());
    }

    @Override public boolean isMemoryConnection() { return false; }
    @Override public boolean isConnecting() { return socket >= 0 && !connected && isConnected(); }
    @Override public SocketAddress getRemoteAddress() { return address; }
    @Override public String getLoggableAddress(boolean logIps) { return address == null ? "local" : logIps ? address.toString() : "IP hidden"; }
    @Override protected String tag() { return "socket-conn"; }

    // --- outbound -------------------------------------------------------------------------------------------------

    @Override
    protected void transmit(byte[] packet) {
        if (socket < 0) throw new IllegalStateException("Sending before the connection was opened");
        byte[] body = packet;
        if (threshold >= 0) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(packet.length + 5);
            if (packet.length < threshold) {
                writeVarInt(out, 0);
                out.write(packet, 0, packet.length);
            } else {
                writeVarInt(out, packet.length);
                if (deflater == null) deflater = new Deflater();
                deflater.reset();
                deflater.setInput(packet);
                deflater.finish();
                byte[] chunk = new byte[8192];
                while (!deflater.finished()) {
                    int n = deflater.deflate(chunk);
                    out.write(chunk, 0, n);
                }
            }
            body = out.toByteArray();
        }
        if (body.length > MAX_FRAME) throw new IllegalArgumentException("Packet too large: " + body.length + " bytes");
        ByteArrayOutputStream frame = new ByteArrayOutputStream(body.length + 3);
        writeVarInt(frame, body.length);
        frame.write(body, 0, body.length);
        byte[] bytes = frame.toByteArray();
        if (encrypt != null) bytes = encrypt.update(bytes);
        bytesOut += bytes.length;
        packetsOut++;
        WebSockets.send(socket, Int8Array.copyFromJavaArray(bytes));
    }

    private static void writeVarInt(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    // --- inbound --------------------------------------------------------------------------------------------------

    @Override
    protected void pollTransport() {
        if (socket < 0) return;
        for (WebSockets.Event e = WebSockets.poll(socket); e != null; e = WebSockets.poll(socket)) {
            String t = e.getT();
            if ("data".equals(t)) {
                byte[] b = e.getB().copyToJavaArray();
                bytesIn += b.length;
                if (decrypt != null) decrypt.update(b, 0, b.length, b, 0); // CFB8 is a stream cipher: in place
                append(b);
                if (!splitFrames()) return;
            } else if ("open".equals(t)) {
                connected = true;
                System.out.println("[socket-conn] connected to " + address);
            } else if ("close".equals(t)) {
                String reason = e.getR();
                System.out.println("[socket-conn] " + address + " closed: " + reason + " (" + packetsIn + " packets / " + bytesIn
                    + " bytes in, " + packetsOut + " / " + bytesOut + " out)");
                socket = -1;
                receiveClose(new DisconnectionDetails(connected
                    ? Component.translatable("disconnect.endOfStream")
                    : Component.translatable("disconnect.genericReason", reason)));
                return;
            }
        }
    }

    private void append(byte[] b) {
        if (accLen + b.length > acc.length) {
            byte[] grown = new byte[Math.max(acc.length * 2, accLen + b.length)];
            System.arraycopy(acc, 0, grown, 0, accLen);
            acc = grown;
        }
        System.arraycopy(b, 0, acc, accLen, b.length);
        accLen += b.length;
    }

    /** Queues every complete frame in the accumulator; false after a framing error (the connection is closed). */
    private boolean splitFrames() {
        int pos = 0;
        while (pos < accLen) {
            int len = 0, shift = 0, p = pos;
            boolean complete = false;
            for (int i = 0; i < 3 && p < accLen; i++) {
                int b = acc[p++];
                len |= (b & 0x7F) << shift;
                shift += 7;
                if ((b & 0x80) == 0) { complete = true; break; }
                if (i == 2) { fail("length wider than 21 bits"); return false; }
            }
            if (!complete) break;
            if (len < 0 || len > MAX_FRAME) { fail("bad frame length " + len); return false; }
            if (accLen - p < len) break;
            byte[] frame = new byte[len];
            System.arraycopy(acc, p, frame, 0, len);
            pos = p + len;
            packetsIn++;
            if (len > 0) receive(frame); // Varint21FrameDecoder skips empty frames
        }
        if (pos > 0) {
            System.arraycopy(acc, pos, acc, 0, accLen - pos);
            accLen -= pos;
        }
        return true;
    }

    private void fail(String why) {
        System.out.println("[socket-conn] framing error from " + address + ": " + why);
        disconnect(Component.translatable("disconnect.genericReason", "Internal Exception: bad packet frame (" + why + ")"));
    }

    @Override
    protected byte[] unwrap(byte[] frame) {
        if (threshold < 0) return frame;
        int dataLen = 0, shift = 0, p = 0;
        while (true) {
            if (p >= frame.length || p >= 5) throw new IllegalStateException("Badly compressed packet: bad length prefix");
            int b = frame[p++];
            dataLen |= (b & 0x7F) << shift;
            shift += 7;
            if ((b & 0x80) == 0) break;
        }
        if (dataLen == 0) {
            if (validateDecompressed && frame.length - p >= threshold)
                throw new IllegalStateException("Badly compressed packet - size of " + (frame.length - p) + " is above server threshold of " + threshold);
            byte[] raw = new byte[frame.length - p];
            System.arraycopy(frame, p, raw, 0, raw.length);
            return raw;
        }
        if (validateDecompressed) {
            if (dataLen < threshold) throw new IllegalStateException("Badly compressed packet - size of " + dataLen + " is below server threshold of " + threshold);
            if (dataLen > MAX_UNCOMPRESSED) throw new IllegalStateException("Badly compressed packet - size of " + dataLen + " is larger than protocol maximum of " + MAX_UNCOMPRESSED);
        }
        if (inflater == null) inflater = new Inflater();
        inflater.reset();
        inflater.setInput(frame, p, frame.length - p);
        byte[] out = new byte[dataLen];
        int n = 0;
        try {
            while (n < dataLen) {
                int k = inflater.inflate(out, n, dataLen - n);
                if (k == 0 && (inflater.finished() || inflater.needsInput())) break;
                n += k;
            }
        } catch (DataFormatException e) {
            throw new IllegalStateException("Badly compressed packet: " + e.getMessage());
        }
        if (n != dataLen) throw new IllegalStateException("Badly compressed packet: " + n + " of " + dataLen + " bytes");
        return out;
    }

    @Override
    public void setupCompression(int threshold, boolean validateDecompressed) {
        System.out.println("[socket-conn] compression threshold " + threshold);
        this.threshold = threshold;
        this.validateDecompressed = validateDecompressed;
    }

    /**
     * Called by the handshake listener right after the ServerboundKeyPacket went out (vanilla adds CipherDecoder/Encoder to
     * the pipeline at this point): every later byte is encrypted, every byte from the server after its own switch decrypted.
     * The server sends nothing between our key packet and its switch, so no received byte is on the wrong side.
     */
    @Override
    public void setEncryptionKey(Cipher decrypt, Cipher encrypt) {
        if (accLen != 0) System.out.println("[socket-conn] warning: " + accLen + " unencrypted bytes pending at the encryption switch");
        this.decrypt = decrypt;
        this.encrypt = encrypt;
        System.out.println("[socket-conn] encryption enabled (" + encrypt.getAlgorithm() + ")");
    }

    @Override
    protected void closeTransport() {
        if (socket >= 0) WebSockets.close(socket);
        socket = -1;
    }
}
