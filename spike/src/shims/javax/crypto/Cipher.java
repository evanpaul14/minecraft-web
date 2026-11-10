package javax.crypto;

import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.NoSuchAlgorithmException;
import java.security.WebRsa;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.spec.IvParameterSpec;

/**
 * Web shim: the two transformations the game uses. "AES/CFB8/NoPadding" (the stream cipher of an encrypted connection,
 * {@code Crypt.getCipher}; key = IV = the shared secret) and "RSA" / "RSA/ECB/PKCS1Padding" (the login handshake,
 * {@code Crypt.cipherData}; see {@link WebRsa}). AES is a plain table implementation; CFB8 runs one block encryption per byte.
 */
public class Cipher {
    public static final int ENCRYPT_MODE = 1, DECRYPT_MODE = 2, WRAP_MODE = 3, UNWRAP_MODE = 4;

    private final String transformation;
    private final boolean rsa;
    private int mode;
    private Key key;
    // AES-CFB8 state
    private int[] roundKeys;
    private int rounds;
    private final byte[] reg = new byte[16];
    private final byte[] ks = new byte[16];
    // RSA input buffer (doFinal works on the whole message)
    private byte[] rsaBuf = new byte[0];

    private Cipher(String transformation, boolean rsa) {
        this.transformation = transformation;
        this.rsa = rsa;
    }

    public static Cipher getInstance(String transformation) throws NoSuchAlgorithmException {
        String t = transformation.toUpperCase().replace(" ", "");
        if (t.equals("AES/CFB8/NOPADDING")) return new Cipher(transformation, false);
        if (t.equals("RSA") || t.equals("RSA/ECB/PKCS1PADDING") || t.equals("RSA/NONE/PKCS1PADDING")) return new Cipher(transformation, true);
        throw new NoSuchAlgorithmException(transformation + " Cipher not available");
    }

    public final String getAlgorithm() { return transformation; }
    public final int getBlockSize() { return rsa ? 0 : 16; }
    public final int getOutputSize(int inputLen) { return rsa ? 512 : inputLen; }
    public final byte[] getIV() { return rsa ? null : reg.clone(); }

    public final void init(int opmode, Key key) throws InvalidKeyException {
        if (rsa) { initRsa(opmode, key); return; }
        // Plain init without an IV: use the key as IV only for the game's own convention; vanilla always passes one.
        byte[] k = key.getEncoded();
        initAes(opmode, k, k);
    }

    public final void init(int opmode, Key key, AlgorithmParameterSpec params) throws InvalidKeyException {
        if (rsa) { initRsa(opmode, key); return; }
        if (!(params instanceof IvParameterSpec iv)) throw new InvalidKeyException("AES/CFB8 needs an IvParameterSpec");
        initAes(opmode, key.getEncoded(), iv.getIV());
    }

    public final void init(int opmode, Key key, java.security.SecureRandom random) throws InvalidKeyException { init(opmode, key); }

    private void initRsa(int opmode, Key key) {
        this.mode = opmode;
        this.key = key;
        rsaBuf = new byte[0];
    }

    private void initAes(int opmode, byte[] k, byte[] iv) throws InvalidKeyException {
        if (k == null || (k.length != 16 && k.length != 24 && k.length != 32)) throw new InvalidKeyException("Invalid AES key length");
        if (iv == null || iv.length != 16) throw new InvalidKeyException("Wrong IV length: must be 16 bytes long");
        this.mode = opmode;
        expandKey(k);
        System.arraycopy(iv, 0, reg, 0, 16);
    }

    // --- update / doFinal --------------------------------------------------------------------------------------------------

    public final byte[] update(byte[] input) { return update(input, 0, input.length); }

    public final byte[] update(byte[] input, int off, int len) {
        if (rsa) { appendRsa(input, off, len); return new byte[0]; }
        byte[] out = new byte[len];
        cfb8(input, off, len, out, 0);
        return out;
    }

    public final int update(byte[] input, int off, int len, byte[] output) { return update(input, off, len, output, 0); }

    public final int update(byte[] input, int off, int len, byte[] output, int outOff) {
        if (rsa) { appendRsa(input, off, len); return 0; }
        if (output.length - outOff < len) throw new IllegalArgumentException("Output buffer too short");
        cfb8(input, off, len, output, outOff);
        return len;
    }

    public final byte[] doFinal() throws GeneralSecurityException { return doFinal(new byte[0]); }

    public final byte[] doFinal(byte[] input) throws GeneralSecurityException { return doFinal(input, 0, input.length); }

    public final byte[] doFinal(byte[] input, int off, int len) throws GeneralSecurityException {
        if (!rsa) return update(input, off, len);
        appendRsa(input, off, len);
        byte[] data = rsaBuf;
        rsaBuf = new byte[0];
        if (key == null) throw new IllegalStateException("Cipher not initialized");
        return mode == ENCRYPT_MODE || mode == WRAP_MODE ? WebRsa.encrypt(key, data) : WebRsa.decrypt(key, data);
    }

    private void appendRsa(byte[] input, int off, int len) {
        byte[] b = new byte[rsaBuf.length + len];
        System.arraycopy(rsaBuf, 0, b, 0, rsaBuf.length);
        System.arraycopy(input, off, b, rsaBuf.length, len);
        rsaBuf = b;
    }

    // --- AES (encryption direction only: CFB uses it both ways) -------------------------------------------------------------

    private void cfb8(byte[] in, int off, int len, byte[] out, int outOff) {
        if (roundKeys == null) throw new IllegalStateException("Cipher not initialized");
        boolean enc = mode == ENCRYPT_MODE;
        byte[] r = reg, k = ks;
        for (int i = 0; i < len; i++) {
            encryptBlock(r, k);
            byte c = in[off + i];
            byte o = (byte) (c ^ k[0]);
            out[outOff + i] = o;
            System.arraycopy(r, 1, r, 0, 15);
            r[15] = enc ? o : c;
        }
    }

    private static final int[] SBOX = new int[256], T0 = new int[256], T1 = new int[256], T2 = new int[256], T3 = new int[256];
    private static final int[] RCON = { 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36 };

    static {
        // S-box from the multiplicative inverse in GF(2^8) and the affine map.
        int p = 1, q = 1;
        int[] sbox = SBOX;
        do {
            p = p ^ ((p << 1) & 0xff) ^ ((p & 0x80) != 0 ? 0x1b : 0);
            q ^= q << 1; q ^= q << 2; q ^= q << 4; q &= 0xff;
            if ((q & 0x80) != 0) q ^= 0x09;
            int x = q ^ rotl8(q, 1) ^ rotl8(q, 2) ^ rotl8(q, 3) ^ rotl8(q, 4);
            sbox[p] = (x ^ 0x63) & 0xff;
        } while (p != 1);
        sbox[0] = 0x63;
        for (int i = 0; i < 256; i++) {
            int s = sbox[i];
            int s2 = ((s << 1) ^ ((s & 0x80) != 0 ? 0x11b : 0)) & 0xff;
            int s3 = s2 ^ s;
            int t = s2 << 24 | s << 16 | s << 8 | s3;
            T0[i] = t;
            T1[i] = Integer.rotateRight(t, 8);
            T2[i] = Integer.rotateRight(t, 16);
            T3[i] = Integer.rotateRight(t, 24);
        }
    }

    private static int rotl8(int x, int n) { return ((x << n) | (x >>> (8 - n))) & 0xff; }

    private void expandKey(byte[] key) {
        int nk = key.length / 4;
        rounds = nk + 6;
        int total = 4 * (rounds + 1);
        int[] w = new int[total];
        for (int i = 0; i < nk; i++) {
            w[i] = (key[4 * i] & 0xff) << 24 | (key[4 * i + 1] & 0xff) << 16 | (key[4 * i + 2] & 0xff) << 8 | (key[4 * i + 3] & 0xff);
        }
        for (int i = nk; i < total; i++) {
            int t = w[i - 1];
            if (i % nk == 0) {
                t = Integer.rotateLeft(t, 8);
                t = sub(t) ^ (RCON[i / nk - 1] << 24);
            } else if (nk > 6 && i % nk == 4) {
                t = sub(t);
            }
            w[i] = w[i - nk] ^ t;
        }
        roundKeys = w;
    }

    private static int sub(int t) {
        return SBOX[t >>> 24] << 24 | SBOX[(t >>> 16) & 0xff] << 16 | SBOX[(t >>> 8) & 0xff] << 8 | SBOX[t & 0xff];
    }

    private void encryptBlock(byte[] in, byte[] out) {
        int[] w = roundKeys;
        int s0 = ((in[0] & 0xff) << 24 | (in[1] & 0xff) << 16 | (in[2] & 0xff) << 8 | (in[3] & 0xff)) ^ w[0];
        int s1 = ((in[4] & 0xff) << 24 | (in[5] & 0xff) << 16 | (in[6] & 0xff) << 8 | (in[7] & 0xff)) ^ w[1];
        int s2 = ((in[8] & 0xff) << 24 | (in[9] & 0xff) << 16 | (in[10] & 0xff) << 8 | (in[11] & 0xff)) ^ w[2];
        int s3 = ((in[12] & 0xff) << 24 | (in[13] & 0xff) << 16 | (in[14] & 0xff) << 8 | (in[15] & 0xff)) ^ w[3];
        int k = 4;
        for (int r = 1; r < rounds; r++) {
            int t0 = T0[s0 >>> 24] ^ T1[(s1 >>> 16) & 0xff] ^ T2[(s2 >>> 8) & 0xff] ^ T3[s3 & 0xff] ^ w[k];
            int t1 = T0[s1 >>> 24] ^ T1[(s2 >>> 16) & 0xff] ^ T2[(s3 >>> 8) & 0xff] ^ T3[s0 & 0xff] ^ w[k + 1];
            int t2 = T0[s2 >>> 24] ^ T1[(s3 >>> 16) & 0xff] ^ T2[(s0 >>> 8) & 0xff] ^ T3[s1 & 0xff] ^ w[k + 2];
            int t3 = T0[s3 >>> 24] ^ T1[(s0 >>> 16) & 0xff] ^ T2[(s1 >>> 8) & 0xff] ^ T3[s2 & 0xff] ^ w[k + 3];
            s0 = t0; s1 = t1; s2 = t2; s3 = t3;
            k += 4;
        }
        int[] S = SBOX;
        int o0 = (S[s0 >>> 24] << 24 | S[(s1 >>> 16) & 0xff] << 16 | S[(s2 >>> 8) & 0xff] << 8 | S[s3 & 0xff]) ^ w[k];
        int o1 = (S[s1 >>> 24] << 24 | S[(s2 >>> 16) & 0xff] << 16 | S[(s3 >>> 8) & 0xff] << 8 | S[s0 & 0xff]) ^ w[k + 1];
        int o2 = (S[s2 >>> 24] << 24 | S[(s3 >>> 16) & 0xff] << 16 | S[(s0 >>> 8) & 0xff] << 8 | S[s1 & 0xff]) ^ w[k + 2];
        int o3 = (S[s3 >>> 24] << 24 | S[(s0 >>> 16) & 0xff] << 16 | S[(s1 >>> 8) & 0xff] << 8 | S[s2 & 0xff]) ^ w[k + 3];
        out[0] = (byte) (o0 >>> 24); out[1] = (byte) (o0 >>> 16); out[2] = (byte) (o0 >>> 8); out[3] = (byte) o0;
        out[4] = (byte) (o1 >>> 24); out[5] = (byte) (o1 >>> 16); out[6] = (byte) (o1 >>> 8); out[7] = (byte) o1;
        out[8] = (byte) (o2 >>> 24); out[9] = (byte) (o2 >>> 16); out[10] = (byte) (o2 >>> 8); out[11] = (byte) o2;
        out[12] = (byte) (o3 >>> 24); out[13] = (byte) (o3 >>> 16); out[14] = (byte) (o3 >>> 8); out[15] = (byte) o3;
    }
}
