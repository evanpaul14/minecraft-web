package javax.crypto;

import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import javax.crypto.spec.SecretKeySpec;

/** Web shim: random AES keys (the login handshake's shared secret, {@code Crypt.generateSecretKey}). */
public class KeyGenerator {
    private int bits = 128;

    private KeyGenerator() {}

    public static KeyGenerator getInstance(String algorithm) throws NoSuchAlgorithmException {
        if (!"AES".equalsIgnoreCase(algorithm)) throw new NoSuchAlgorithmException(algorithm + " KeyGenerator not available");
        return new KeyGenerator();
    }

    public final String getAlgorithm() { return "AES"; }
    public final void init(int keysize) {
        if (keysize != 128 && keysize != 192 && keysize != 256) throw new IllegalArgumentException("Wrong keysize: must be 128, 192 or 256");
        bits = keysize;
    }
    public final void init(int keysize, SecureRandom random) { init(keysize); }
    public final void init(SecureRandom random) {}

    public final SecretKey generateKey() {
        byte[] k = new byte[bits / 8];
        new SecureRandom().nextBytes(k);
        return new SecretKeySpec(k, "AES");
    }
}
