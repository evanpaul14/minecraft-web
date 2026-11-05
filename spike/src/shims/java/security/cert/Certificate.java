package java.security.cert;

public abstract class Certificate implements java.io.Serializable {
    protected Certificate(String type) {}
    public abstract byte[] getEncoded() throws CertificateEncodingException;
}
