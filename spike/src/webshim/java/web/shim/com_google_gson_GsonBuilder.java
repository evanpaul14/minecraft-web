package web.shim;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** Every Gson gets {@link AuthlibJson} (authlib's records cannot be built by Gson's reflection under TeaVM). */
public final class com_google_gson_GsonBuilder {
    private com_google_gson_GsonBuilder() {}

    public static Gson override_create(GsonBuilder self) {
        return self.registerTypeAdapterFactory(AuthlibJson.INSTANCE).create();
    }
}
