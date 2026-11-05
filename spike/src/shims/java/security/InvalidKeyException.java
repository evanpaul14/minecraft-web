package java.security;

public class InvalidKeyException extends GeneralSecurityException {
    public InvalidKeyException() {}
    public InvalidKeyException(String msg) { super(msg); }
    public InvalidKeyException(Throwable cause) { super(cause); }
}
