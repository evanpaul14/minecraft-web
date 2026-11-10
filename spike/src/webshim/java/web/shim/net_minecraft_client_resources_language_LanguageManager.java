package web.shim;

import net.minecraft.client.resources.language.LanguageManager;

/** Lang files outside the jar are fetched when a language is picked (see {@link WebAssets#selectLanguage}). */
public final class net_minecraft_client_resources_language_LanguageManager {
    private net_minecraft_client_resources_language_LanguageManager() {}

    public static void override_setSelected(LanguageManager self, String code) {
        WebAssets.selectLanguage(code);
        self.setSelected(code);
    }
}
