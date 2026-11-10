package web.shim.access;

import net.minecraft.client.gui.screens.packs.PackSelectionScreen;

/** Bridges to private {@code PackSelectionScreen} members (see RedirectTransformer.rewriteAccessCalls). Never executed. */
public final class net_minecraft_client_gui_screens_packs_PackSelectionScreen {
    private net_minecraft_client_gui_screens_packs_PackSelectionScreen() {}

    public static native void reload(PackSelectionScreen self);
}
