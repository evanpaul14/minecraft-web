package java.security;

import java.math.BigInteger;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;

/**
 * Web shim (not a JDK class): RSA for {@link KeyFactory}, {@link Signature} and javax.crypto.Cipher. DER parsing of X.509
 * SubjectPublicKeyInfo and PKCS#8 keys, the raw RSA operation on {@link BigInteger}, and PKCS#1 v1.5 padding (type 1 for
 * signatures, type 2 for encryption). Enough for the login handshake (encrypting the shared secret with the server's key) and
 * for checking Mojang's signatures on profile textures.
 */
public final class WebRsa {
    private WebRsa() {}

    /** rsaEncryption, 1.2.840.113549.1.1.1 */
    private static final byte[] RSA_OID = { 0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01 };

    public static final class PublicKeyImpl implements RSAPublicKey {
        private final BigInteger n, e;
        private final byte[] encoded;
        PublicKeyImpl(BigInteger n, BigInteger e, byte[] encoded) { this.n = n; this.e = e; this.encoded = encoded; }
        @Override public BigInteger getModulus() { return n; }
        @Override public BigInteger getPublicExponent() { return e; }
        @Override public String getAlgorithm() { return "RSA"; }
        @Override public String getFormat() { return "X.509"; }
        @Override public byte[] getEncoded() { return encoded.clone(); }
        @Override public boolean equals(Object o) {
            return o instanceof RSAPublicKey k && n.equals(k.getModulus()) && e.equals(k.getPublicExponent());
        }
        @Override public int hashCode() { return n.hashCode() * 31 + e.hashCode(); }
        @Override public String toString() { return "RSA public key, " + n.bitLength() + " bits"; }
    }

    public static final class PrivateKeyImpl implements RSAPrivateKey {
        private final BigInteger n, d;
        private final byte[] encoded;
        PrivateKeyImpl(BigInteger n, BigInteger d, byte[] encoded) { this.n = n; this.d = d; this.encoded = encoded; }
        @Override public BigInteger getModulus() { return n; }
        @Override public BigInteger getPrivateExponent() { return d; }
        @Override public String getAlgorithm() { return "RSA"; }
        @Override public String getFormat() { return "PKCS#8"; }
        @Override public byte[] getEncoded() { return encoded.clone(); }
        @Override public String toString() { return "RSA private key, " + n.bitLength() + " bits"; }
    }

    // --- DER -----------------------------------------------------------------------------------------------------------

    private static final class Der {
        final byte[] b;
        int pos;
        final int end;
        Der(byte[] b, int pos, int end) { this.b = b; this.pos = pos; this.end = end; }

        /** Reads a tag and length; returns the reader of its contents and moves past it. */
        Der next(int expectedTag) throws InvalidKeySpecException {
            if (pos + 2 > end) throw new InvalidKeySpecException("truncated DER");
            int tag = b[pos++] & 0xff;
            if (tag != expectedTag) throw new InvalidKeySpecException("DER tag " + tag + ", expected " + expectedTag);
            int len = b[pos++] & 0xff;
            if (len >= 0x80) {
                int n = len & 0x7f;
                if (n == 0 || n > 4) throw new InvalidKeySpecException("bad DER length");
                len = 0;
                for (int i = 0; i < n; i++) {
                    if (pos >= end) throw new InvalidKeySpecException("truncated DER");
                    len = len << 8 | (b[pos++] & 0xff);
                }
            }
            if (len < 0 || pos + len > end) throw new InvalidKeySpecException("truncated DER");
            Der inner = new Der(b, pos, pos + len);
            pos += len;
            return inner;
        }

        BigInteger integer() throws InvalidKeySpecException {
            Der i = next(0x02);
            byte[] v = new byte[i.end - i.pos];
            System.arraycopy(b, i.pos, v, 0, v.length);
            return new BigInteger(v);
        }

        boolean rsaAlgorithm() throws InvalidKeySpecException {
            Der alg = next(0x30);
            Der oid = alg.next(0x06);
            int n = oid.end - oid.pos;
            if (n != RSA_OID.length) return false;
            for (int i = 0; i < n; i++) if (b[oid.pos + i] != RSA_OID[i]) return false;
            return true;
        }
    }

    /** X.509 SubjectPublicKeyInfo (or a bare PKCS#1 RSAPublicKey) to a key. */
    public static PublicKeyImpl publicKey(byte[] der) throws InvalidKeySpecException {
        try {
            Der top = new Der(der, 0, der.length).next(0x30);
            if (der.length > 2 && top.pos < top.end && (der[top.pos] & 0xff) == 0x02) { // PKCS#1 RSAPublicKey
                BigInteger n = top.integer(), e = top.integer();
                return new PublicKeyImpl(n, e, der.clone());
            }
            if (!top.rsaAlgorithm()) throw new InvalidKeySpecException("not an RSA key");
            Der bits = top.next(0x03);
            if (bits.b[bits.pos] != 0) throw new InvalidKeySpecException("unused bits in key");
            bits.pos++;
            Der seq = bits.next(0x30);
            BigInteger n = seq.integer(), e = seq.integer();
            return new PublicKeyImpl(n, e, der.clone());
        } catch (InvalidKeySpecException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new InvalidKeySpecException("bad RSA public key: " + ex);
        }
    }

    /** PKCS#8 PrivateKeyInfo (or a bare PKCS#1 RSAPrivateKey) to a key. */
    public static PrivateKeyImpl privateKey(byte[] der) throws InvalidKeySpecException {
        try {
            Der top = new Der(der, 0, der.length).next(0x30);
            top.integer(); // version
            Der rsa;
            if (top.pos < top.end && (der[top.pos] & 0xff) == 0x30) {
                if (!top.rsaAlgorithm()) throw new InvalidKeySpecException("not an RSA key");
                Der oct = top.next(0x04);
                rsa = oct.next(0x30);
                rsa.integer(); // RSAPrivateKey version
            } else {
                rsa = top; // PKCS#1: version already read
            }
            BigInteger n = rsa.integer();
            rsa.integer(); // e
            BigInteger d = rsa.integer();
            return new PrivateKeyImpl(n, d, der.clone());
        } catch (InvalidKeySpecException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new InvalidKeySpecException("bad RSA private key: " + ex);
        }
    }

    // --- raw RSA and PKCS#1 v1.5 ------------------------------------------------------------------------------------------

    static int modulusBytes(BigInteger n) { return (n.bitLength() + 7) / 8; }

    /** m^exp mod n as a big-endian array of exactly k bytes. */
    static byte[] apply(byte[] m, BigInteger exp, BigInteger n) throws InvalidKeyException {
        int k = modulusBytes(n);
        BigInteger x = new BigInteger(1, m);
        if (x.compareTo(n) >= 0) throw new InvalidKeyException("message representative out of range");
        byte[] r = x.modPow(exp, n).toByteArray();
        if (r.length == k) return r;
        byte[] out = new byte[k];
        if (r.length > k) System.arraycopy(r, r.length - k, out, 0, k); // leading sign byte
        else System.arraycopy(r, 0, out, k - r.length, r.length);
        return out;
    }

    static BigInteger modulus(Key key) throws InvalidKeyException {
        if (key instanceof RSAPublicKey k) return k.getModulus();
        if (key instanceof RSAPrivateKey k) return k.getModulus();
        throw new InvalidKeyException("not an RSA key: " + key);
    }

    static BigInteger exponent(Key key) throws InvalidKeyException {
        if (key instanceof RSAPublicKey k) return k.getPublicExponent();
        if (key instanceof RSAPrivateKey k) return k.getPrivateExponent();
        throw new InvalidKeyException("not an RSA key: " + key);
    }

    /** PKCS#1 v1.5 encryption with a public key (or "signing" with a private one: block type 1). */
    public static byte[] encrypt(Key key, byte[] data) throws GeneralSecurityException {
        BigInteger n = modulus(key);
        int k = modulusBytes(n);
        if (data.length > k - 11) throw new GeneralSecurityException("Data must not be longer than " + (k - 11) + " bytes");
        byte[] em = new byte[k];
        boolean pub = key instanceof RSAPublicKey;
        em[1] = (byte) (pub ? 2 : 1);
        int ps = k - 3 - data.length;
        if (pub) {
            SecureRandom rnd = new SecureRandom();
            byte[] one = new byte[1];
            for (int i = 0; i < ps; i++) {
                do rnd.nextBytes(one); while (one[0] == 0);
                em[2 + i] = one[0];
            }
        } else {
            for (int i = 0; i < ps; i++) em[2 + i] = (byte) 0xff;
        }
        System.arraycopy(data, 0, em, 3 + ps, data.length);
        return apply(em, exponent(key), n);
    }

    /** Inverse of {@link #encrypt}: the private key undoes type 2, the public key undoes type 1. */
    public static byte[] decrypt(Key key, byte[] data) throws GeneralSecurityException {
        BigInteger n = modulus(key);
        int k = modulusBytes(n);
        if (data.length != k) throw new GeneralSecurityException("Ciphertext length " + data.length + ", expected " + k);
        byte[] em = apply(data, exponent(key), n);
        int type = key instanceof RSAPublicKey ? 1 : 2;
        if (em[0] != 0 || em[1] != type) throw new GeneralSecurityException("Decryption error");
        int i = 2;
        while (i < k && em[i] != 0) {
            if (type == 1 && em[i] != (byte) 0xff) throw new GeneralSecurityException("Decryption error");
            i++;
        }
        if (i >= k || i < 10) throw new GeneralSecurityException("Decryption error");
        byte[] out = new byte[k - i - 1];
        System.arraycopy(em, i + 1, out, 0, out.length);
        return out;
    }
}
