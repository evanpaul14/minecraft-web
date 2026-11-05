package java.security;

import java.nio.ByteBuffer;

/** Web shim: MD5, SHA-1, SHA-256 in pure Java (no JCA providers in the browser). */
public abstract class MessageDigest {
    private final String algorithm;

    protected MessageDigest(String algorithm) { this.algorithm = algorithm; }

    public static MessageDigest getInstance(String algorithm) throws NoSuchAlgorithmException {
        String a = algorithm.toUpperCase();
        switch (a) {
            case "MD5": return new Impl("MD5", 16, 0);
            case "SHA-1": case "SHA1": case "SHA": return new Impl("SHA-1", 20, 1);
            case "SHA-256": case "SHA256": return new Impl("SHA-256", 32, 2);
            default: throw new NoSuchAlgorithmException(algorithm + " MessageDigest not available");
        }
    }

    public final String getAlgorithm() { return algorithm; }
    public final int getDigestLength() { return engineGetDigestLength(); }

    public void update(byte input) { engineUpdate(new byte[] { input }, 0, 1); }
    public void update(byte[] input, int offset, int len) { engineUpdate(input, offset, len); }
    public void update(byte[] input) { engineUpdate(input, 0, input.length); }
    public final void update(ByteBuffer input) {
        byte[] b = new byte[input.remaining()];
        input.get(b);
        engineUpdate(b, 0, b.length);
    }

    public byte[] digest() { return engineDigest(); }
    public byte[] digest(byte[] input) { update(input); return digest(); }
    public void reset() { engineReset(); }

    public static boolean isEqual(byte[] a, byte[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        int r = 0;
        for (int i = 0; i < a.length; i++) r |= a[i] ^ b[i];
        return r == 0;
    }

    public String toString() { return algorithm + " Message Digest"; }

    protected abstract int engineGetDigestLength();
    protected abstract void engineUpdate(byte[] input, int offset, int len);
    protected abstract byte[] engineDigest();
    protected abstract void engineReset();

    /** kind: 0 = MD5, 1 = SHA-1, 2 = SHA-256. */
    private static final class Impl extends MessageDigest {
        private static final int[] K256 = {
            0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
            0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
            0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
            0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2 };
        private static final int[] S5 = { 7, 12, 17, 22, 5, 9, 14, 20, 4, 11, 16, 23, 6, 10, 15, 21 };
        private static final int[] K5 = new int[64];
        static {
            for (int i = 0; i < 64; i++) K5[i] = (int) (long) Math.floor(Math.abs(Math.sin(i + 1)) * 4294967296.0);
        }

        private final int kind;
        private final int len;
        private int[] state;
        private final byte[] block = new byte[64];
        private int blockLen;
        private long total;

        Impl(String name, int len, int kind) {
            super(name);
            this.len = len;
            this.kind = kind;
            engineReset();
        }

        protected int engineGetDigestLength() { return len; }

        protected void engineReset() {
            blockLen = 0;
            total = 0;
            switch (kind) {
                case 0: state = new int[] { 0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476 }; break;
                case 1: state = new int[] { 0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476, 0xc3d2e1f0 }; break;
                default: state = new int[] { 0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19 };
            }
        }

        protected void engineUpdate(byte[] in, int off, int n) {
            total += n;
            for (int i = 0; i < n; i++) {
                block[blockLen++] = in[off + i];
                if (blockLen == 64) { compress(block); blockLen = 0; }
            }
        }

        protected byte[] engineDigest() {
            long bits = total * 8;
            byte[] pad = new byte[(blockLen < 56 ? 56 : 120) - blockLen + 8];
            pad[0] = (byte) 0x80;
            for (int i = 0; i < 8; i++) {
                pad[pad.length - 8 + i] = (byte) (kind == 0 ? bits >>> (8 * i) : bits >>> (56 - 8 * i));
            }
            long saved = total;
            engineUpdate(pad, 0, pad.length);
            total = saved;
            byte[] out = new byte[len];
            for (int i = 0; i < len; i++) {
                int w = state[i / 4];
                out[i] = (byte) (kind == 0 ? w >>> (8 * (i % 4)) : w >>> (24 - 8 * (i % 4)));
            }
            engineReset();
            return out;
        }

        private void compress(byte[] b) {
            if (kind == 0) md5(b); else if (kind == 1) sha1(b); else sha256(b);
        }

        private void md5(byte[] b) {
            int[] x = new int[16];
            for (int i = 0; i < 16; i++) {
                x[i] = (b[4 * i] & 0xff) | (b[4 * i + 1] & 0xff) << 8 | (b[4 * i + 2] & 0xff) << 16 | (b[4 * i + 3] & 0xff) << 24;
            }
            int a = state[0], bb = state[1], c = state[2], d = state[3];
            for (int i = 0; i < 64; i++) {
                int f, g;
                if (i < 16) { f = (bb & c) | (~bb & d); g = i; }
                else if (i < 32) { f = (d & bb) | (~d & c); g = (5 * i + 1) & 15; }
                else if (i < 48) { f = bb ^ c ^ d; g = (3 * i + 5) & 15; }
                else { f = c ^ (bb | ~d); g = (7 * i) & 15; }
                int s = S5[(i / 16) * 4 + (i % 4)];
                int t = d;
                d = c;
                c = bb;
                bb = bb + Integer.rotateLeft(a + f + K5[i] + x[g], s);
                a = t;
            }
            state[0] += a; state[1] += bb; state[2] += c; state[3] += d;
        }

        private void sha1(byte[] b) {
            int[] w = new int[80];
            for (int i = 0; i < 16; i++) {
                w[i] = (b[4 * i] & 0xff) << 24 | (b[4 * i + 1] & 0xff) << 16 | (b[4 * i + 2] & 0xff) << 8 | (b[4 * i + 3] & 0xff);
            }
            for (int i = 16; i < 80; i++) w[i] = Integer.rotateLeft(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
            int a = state[0], bb = state[1], c = state[2], d = state[3], e = state[4];
            for (int i = 0; i < 80; i++) {
                int f, k;
                if (i < 20) { f = (bb & c) | (~bb & d); k = 0x5a827999; }
                else if (i < 40) { f = bb ^ c ^ d; k = 0x6ed9eba1; }
                else if (i < 60) { f = (bb & c) | (bb & d) | (c & d); k = 0x8f1bbcdc; }
                else { f = bb ^ c ^ d; k = 0xca62c1d6; }
                int t = Integer.rotateLeft(a, 5) + f + e + k + w[i];
                e = d; d = c; c = Integer.rotateLeft(bb, 30); bb = a; a = t;
            }
            state[0] += a; state[1] += bb; state[2] += c; state[3] += d; state[4] += e;
        }

        private void sha256(byte[] b) {
            int[] w = new int[64];
            for (int i = 0; i < 16; i++) {
                w[i] = (b[4 * i] & 0xff) << 24 | (b[4 * i + 1] & 0xff) << 16 | (b[4 * i + 2] & 0xff) << 8 | (b[4 * i + 3] & 0xff);
            }
            for (int i = 16; i < 64; i++) {
                int s0 = Integer.rotateRight(w[i - 15], 7) ^ Integer.rotateRight(w[i - 15], 18) ^ (w[i - 15] >>> 3);
                int s1 = Integer.rotateRight(w[i - 2], 17) ^ Integer.rotateRight(w[i - 2], 19) ^ (w[i - 2] >>> 10);
                w[i] = w[i - 16] + s0 + w[i - 7] + s1;
            }
            int a = state[0], bb = state[1], c = state[2], d = state[3], e = state[4], f = state[5], g = state[6], h = state[7];
            for (int i = 0; i < 64; i++) {
                int s1 = Integer.rotateRight(e, 6) ^ Integer.rotateRight(e, 11) ^ Integer.rotateRight(e, 25);
                int ch = (e & f) ^ (~e & g);
                int t1 = h + s1 + ch + K256[i] + w[i];
                int s0 = Integer.rotateRight(a, 2) ^ Integer.rotateRight(a, 13) ^ Integer.rotateRight(a, 22);
                int maj = (a & bb) ^ (a & c) ^ (bb & c);
                int t2 = s0 + maj;
                h = g; g = f; f = e; e = d + t1; d = c; c = bb; bb = a; a = t1 + t2;
            }
            state[0] += a; state[1] += bb; state[2] += c; state[3] += d;
            state[4] += e; state[5] += f; state[6] += g; state[7] += h;
        }
    }
}
