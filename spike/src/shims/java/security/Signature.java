package java.security;

/** Web shim: types only until Phase 6. */
public abstract class Signature {
    protected Signature(String algorithm) {}
    public static Signature getInstance(String algorithm) throws NoSuchAlgorithmException { throw new NoSuchAlgorithmException(algorithm + " Signature not available on the web yet"); }
    public final void initVerify(PublicKey publicKey) throws InvalidKeyException { throw new InvalidKeyException("not available on the web yet"); }
    public final void initSign(PrivateKey privateKey) throws InvalidKeyException { throw new InvalidKeyException("not available on the web yet"); }
    public final void update(byte[] data) throws SignatureException { throw new SignatureException("not available on the web yet"); }
    public final void update(byte[] data, int off, int len) throws SignatureException { throw new SignatureException("not available on the web yet"); }
    public final byte[] sign() throws SignatureException { throw new SignatureException("not available on the web yet"); }
    public final boolean verify(byte[] signature) throws SignatureException { throw new SignatureException("not available on the web yet"); }
}
