package web.shim;

import com.google.gson.internal.GsonTypes;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;
import java.util.List;

/**
 * Gson's TypeToken reads the generic superclass of an anonymous subclass, which TeaVM cannot reflect. Known tokens are
 * mapped to their real type here (the game has two: Options$1, SoundManager$1); unknown ones fall back to the anonymous class so they at least construct.
 */
public final class com_google_gson_reflect_TypeToken {
    private com_google_gson_reflect_TypeToken() {}

    public static Type override_getTypeTokenTypeArgument(TypeToken<?> self) {
        String name = self.getClass().getName();
        if (name.equals("net.minecraft.client.Options$1")) {
            return GsonTypes.newParameterizedTypeWithOwner(null, List.class, String.class);
        }
        if (name.equals("net.minecraft.client.sounds.SoundManager$1")) { // sounds.json
            return GsonTypes.newParameterizedTypeWithOwner(null, java.util.Map.class, String.class,
                net.minecraft.client.resources.sounds.SoundEventRegistration.class);
        }
        return self.getClass();
    }
}
