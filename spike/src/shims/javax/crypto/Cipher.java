package javax.crypto;

import java.security.InvalidKeyException;
import java.security.Key;
import java.security.NoSuchAlgorithmException;

/** Web shim: types only until Phase 6. */
public class Cipher {
    public static final int ENCRYPT_MODE = 1, DECRYPT_MODE = 2;
    private Cipher() {}
    public static Cipher getInstance(String transformation) throws NoSuchAlgorithmException { throw new NoSuchAlgorithmException(transformation + " Cipher not available on the web yet"); }
    public final void init(int opmode, Key key) throws InvalidKeyException { throw new InvalidKeyException("not available on the web yet"); }
    public final byte[] update(byte[] input) { throw new UnsupportedOperationException(); }
    public final int update(byte[] input, int off, int len, byte[] output, int outOff) { throw new UnsupportedOperationException(); }
    public final int update(byte[] input, int off, int len, byte[] output) { throw new UnsupportedOperationException(); }
    public final byte[] doFinal(byte[] input) { throw new UnsupportedOperationException(); }
    public final int getBlockSize() { return 16; }
    public final int getOutputSize(int inputLen) { return inputLen; }
}
