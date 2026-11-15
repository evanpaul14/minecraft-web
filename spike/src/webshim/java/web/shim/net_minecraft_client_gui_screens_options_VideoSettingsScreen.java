package web.shim;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;

/**
 * The Display group of Video Settings without "Graphics API" (Default/OpenGL/Vulkan): the browser has one backend, WebGPU
 * (see net_minecraft_client_PreferredGraphicsApi), so the choice would do nothing but ask for a restart. Same entries and
 * order as vanilla otherwise. The macOS fullscreen-menu option is dropped too: it only exists for the desktop macOS client.
 */
public final class net_minecraft_client_gui_screens_options_VideoSettingsScreen {
    private net_minecraft_client_gui_screens_options_VideoSettingsScreen() {}

    public static OptionInstance<?>[] override_displayOptions(Options options) {
        return new OptionInstance<?>[] {
            options.framerateLimit(), options.enableVsync(), options.inactivityFpsLimit(), options.guiScale(),
            options.fullscreen(), options.exclusiveFullscreen(), options.gamma()
        };
    }
}
