package web.shim;

import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Util;

/**
 * World icons: vanilla takes the icon only while {@code getSingleplayerServer()} is a running IntegratedServer, which a world in
 * the server worker never has, so icon.png was never written. These are the same steps with the worker world's icon file
 * ({@link ServerLink#iconFile}): once a second, skip if the icon exists, else vanilla {@code takeAutoScreenshot} (more than 10
 * sections rendered and the meshing queue empty), which writes a 64x64 crop on the IO pool.
 *
 * <p>Fallback: with the clamped view distance and a spawn facing the sky, the rendered-section count can stay at 10 or less for
 * good (run i1: 0-8 for 90 s), so after 20 s in the world with everything meshed the icon is taken anyway.
 */
public final class net_minecraft_client_renderer_GameRenderer {
    private net_minecraft_client_renderer_GameRenderer() {}

    private static final long FALLBACK_MS = 20_000L;
    private static Path waitingFor;
    private static long since, lastAttempt;

    public static void override_tryTakeScreenshotIfNeeded(GameRenderer self) {
        if (web.shim.access.net_minecraft_client_renderer_GameRenderer.field_get_hasWorldScreenshot(self)) return;
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isLocalServer()) return;
        long now = Util.getMillis();
        if (now - web.shim.access.net_minecraft_client_renderer_GameRenderer.field_get_lastScreenshotAttempt(self) < 1000L) return;
        web.shim.access.net_minecraft_client_renderer_GameRenderer.field_set_lastScreenshotAttempt(self, now);
        Path icon = ServerLink.iconFile();
        if (icon == null) return;
        if (Files.isRegularFile(icon)) {
            web.shim.access.net_minecraft_client_renderer_GameRenderer.field_set_hasWorldScreenshot(self, true);
            return;
        }
        if (!icon.equals(waitingFor) || now - lastAttempt > 5000L) { waitingFor = icon; since = now; } // a new world session
        lastAttempt = now;
        int sections = mc.levelExtractor.countRenderedSections();
        if (sections <= 10 && sections > 0 && now - since > FALLBACK_MS && mc.levelRenderer.hasRenderedAllSections()) {
            System.out.println("[icon] " + sections + " sections rendered after " + (now - since) / 1000 + " s: taking the world icon anyway");
            Screenshot.takeScreenshot(self.mainRenderTarget(),
                image -> web.shim.access.net_minecraft_client_renderer_GameRenderer.static_lambda$takeAutoScreenshot$0(icon, image));
            return;
        }
        web.shim.access.net_minecraft_client_renderer_GameRenderer.takeAutoScreenshot(self, icon);
    }
}
