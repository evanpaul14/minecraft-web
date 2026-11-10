package web.shim;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import javax.crypto.SecretKey;
import net.minecraft.util.CryptException;

/**
 * The login handshake's server hash. Vanilla encodes the server id with {@code getBytes("ISO_8859_1")}; TeaVM does not know
 * that charset alias (UnsupportedEncodingException, "Protocol error" on every online-mode login), so the same digest is
 * computed with {@link StandardCharsets#ISO_8859_1}.
 */
public final class net_minecraft_util_Crypt {
    private net_minecraft_util_Crypt() {}

    public static byte[] override_digestData(String serverId, PublicKey publicKey, SecretKey secretKey) throws CryptException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            md.update(serverId.getBytes(StandardCharsets.ISO_8859_1));
            md.update(secretKey.getEncoded());
            md.update(publicKey.getEncoded());
            return md.digest();
        } catch (Exception e) {
            throw new CryptException(e);
        }
    }
}
