package java.security;

public class SignatureException extends GeneralSecurityException {
    public SignatureException() {}
    public SignatureException(String msg) { super(msg); }
    public SignatureException(Throwable cause) { super(cause); }
}
