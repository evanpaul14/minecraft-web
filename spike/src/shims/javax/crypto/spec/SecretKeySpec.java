package javax.crypto.spec;

import java.security.MessageDigest;
import java.security.spec.KeySpec;
import java.util.Arrays;
import javax.crypto.SecretKey;

public class SecretKeySpec implements KeySpec, SecretKey {
    private final byte[] key;
    private final String algorithm;

    public SecretKeySpec(byte[] key, String algorithm) {
        if (key == null || algorithm == null) throw new IllegalArgumentException("Missing argument");
        if (key.length == 0) throw new IllegalArgumentException("Empty key");
        this.key = key.clone();
        this.algorithm = algorithm;
    }

    public SecretKeySpec(byte[] key, int offset, int len, String algorithm) {
        this(Arrays.copyOfRange(key, offset, offset + len), algorithm);
    }

    @Override public String getAlgorithm() { return algorithm; }
    @Override public String getFormat() { return "RAW"; }
    @Override public byte[] getEncoded() { return key.clone(); }
    @Override public int hashCode() { return Arrays.hashCode(key) ^ algorithm.toLowerCase().hashCode(); }
    @Override public boolean equals(Object o) {
        return o instanceof SecretKey k && algorithm.equalsIgnoreCase(k.getAlgorithm()) && MessageDigest.isEqual(key, k.getEncoded());
    }
}
