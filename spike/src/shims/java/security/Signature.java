package java.security;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

/**
 * Web shim: PKCS#1 v1.5 RSA signatures (SHA1withRSA for Mojang's texture signatures, SHA256withRSA for chat signing), on
 * {@link MessageDigest} and {@link WebRsa}.
 */
public abstract class Signature {
    private static final byte[] SHA1_PREFIX = { 0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14 };
    private static final byte[] SHA256_PREFIX = { 0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, (byte) 0x86, 0x48, 0x01, 0x65, 0x03, 0x04,
        0x02, 0x01, 0x05, 0x00, 0x04, 0x20 };

    private final String algorithm;

    protected Signature(String algorithm) { this.algorithm = algorithm; }

    public static Signature getInstance(String algorithm) throws NoSuchAlgorithmException {
        String a = algorithm.toUpperCase();
        if (a.equals("SHA1WITHRSA")) return new Rsa(algorithm, "SHA-1", SHA1_PREFIX);
        if (a.equals("SHA256WITHRSA")) return new Rsa(algorithm, "SHA-256", SHA256_PREFIX);
        throw new NoSuchAlgorithmException(algorithm + " Signature not available");
    }

    public final String getAlgorithm() { return algorithm; }

    public abstract void initVerify(PublicKey publicKey) throws InvalidKeyException;
    public abstract void initSign(PrivateKey privateKey) throws InvalidKeyException;
    public abstract void update(byte[] data, int off, int len) throws SignatureException;
    public final void update(byte[] data) throws SignatureException { update(data, 0, data.length); }
    public final void update(byte b) throws SignatureException { update(new byte[] { b }, 0, 1); }
    public abstract byte[] sign() throws SignatureException;
    public abstract boolean verify(byte[] signature) throws SignatureException;

    private static final class Rsa extends Signature {
        private final MessageDigest md;
        private final byte[] prefix;
        private Key key;

        Rsa(String name, String digest, byte[] prefix) throws NoSuchAlgorithmException {
            super(name);
            this.md = MessageDigest.getInstance(digest);
            this.prefix = prefix;
        }

        @Override public void initVerify(PublicKey k) throws InvalidKeyException {
            if (!(k instanceof RSAPublicKey)) throw new InvalidKeyException("not an RSA public key");
            key = k;
            md.reset();
        }

        @Override public void initSign(PrivateKey k) throws InvalidKeyException {
            if (!(k instanceof RSAPrivateKey)) throw new InvalidKeyException("not an RSA private key");
            key = k;
            md.reset();
        }

        @Override public void update(byte[] data, int off, int len) throws SignatureException {
            if (key == null) throw new SignatureException("not initialized");
            md.update(data, off, len);
        }

        private byte[] digestInfo() {
            byte[] h = md.digest();
            byte[] t = new byte[prefix.length + h.length];
            System.arraycopy(prefix, 0, t, 0, prefix.length);
            System.arraycopy(h, 0, t, prefix.length, h.length);
            return t;
        }

        @Override public byte[] sign() throws SignatureException {
            if (!(key instanceof RSAPrivateKey)) throw new SignatureException("not initialized for signing");
            try { return WebRsa.encrypt(key, digestInfo()); } catch (GeneralSecurityException e) { throw new SignatureException(e); }
        }

        @Override public boolean verify(byte[] signature) throws SignatureException {
            if (!(key instanceof RSAPublicKey)) throw new SignatureException("not initialized for verification");
            byte[] expected = digestInfo();
            byte[] got;
            try {
                got = WebRsa.decrypt(key, signature);
            } catch (GeneralSecurityException e) {
                return false;
            }
            return MessageDigest.isEqual(expected, got);
        }
    }
}
