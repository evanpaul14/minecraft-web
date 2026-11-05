package java.net;

/** Web shim: never consulted, since requests go through fetch. */
public abstract class Authenticator {
    private static Authenticator theAuthenticator;

    public static synchronized void setDefault(Authenticator a) { theAuthenticator = a; }
    public static Authenticator getDefault() { return theAuthenticator; }

    protected PasswordAuthentication getPasswordAuthentication() { return null; }
}
