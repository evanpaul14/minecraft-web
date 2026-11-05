package java.security.spec;

public abstract class EncodedKeySpec implements KeySpec {
    private final byte[] encoded;
    public EncodedKeySpec(byte[] encodedKey) { this.encoded = encodedKey.clone(); }
    public byte[] getEncoded() { return encoded.clone(); }
    public abstract String getFormat();
}
