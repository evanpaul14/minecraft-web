package java.security;

import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;

/** Web shim: types only until Phase 6 supplies SubtleCrypto / pure-Java RSA. */
public class KeyFactory {
    private KeyFactory() {}
    public static KeyFactory getInstance(String algorithm) throws NoSuchAlgorithmException { throw new NoSuchAlgorithmException(algorithm + " KeyFactory not available on the web yet"); }
    public final PublicKey generatePublic(KeySpec spec) throws InvalidKeySpecException { throw new InvalidKeySpecException("not available on the web yet"); }
    public final PrivateKey generatePrivate(KeySpec spec) throws InvalidKeySpecException { throw new InvalidKeySpecException("not available on the web yet"); }
}
