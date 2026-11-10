package java.security;

import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/** Web shim: RSA keys from their X.509 / PKCS#8 encodings (see {@link WebRsa}). */
public class KeyFactory {
    private final String algorithm;

    private KeyFactory(String algorithm) { this.algorithm = algorithm; }

    public static KeyFactory getInstance(String algorithm) throws NoSuchAlgorithmException {
        if (!"RSA".equalsIgnoreCase(algorithm)) throw new NoSuchAlgorithmException(algorithm + " KeyFactory not available");
        return new KeyFactory("RSA");
    }

    public final String getAlgorithm() { return algorithm; }

    public final PublicKey generatePublic(KeySpec spec) throws InvalidKeySpecException {
        if (spec instanceof X509EncodedKeySpec x) return WebRsa.publicKey(x.getEncoded());
        throw new InvalidKeySpecException("Only X509EncodedKeySpec is supported");
    }

    public final PrivateKey generatePrivate(KeySpec spec) throws InvalidKeySpecException {
        if (spec instanceof PKCS8EncodedKeySpec p) return WebRsa.privateKey(p.getEncoded());
        throw new InvalidKeySpecException("Only PKCS8EncodedKeySpec is supported");
    }
}
