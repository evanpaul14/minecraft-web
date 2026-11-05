package web.shim;

import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import java.util.List;

/** The single "monitor" is the screen the page sits on. */
public final class com_mojang_blaze3d_platform_Monitor {
    private com_mojang_blaze3d_platform_Monitor() {}

    public static Monitor override_tryCreate(int id) {
        int w = WebHost.screenWidth();
        int h = WebHost.screenHeight();
        VideoMode mode = new VideoMode(w, h, 8, 8, 8, WebHost.refreshRate());
        return new Monitor("Browser display", id, List.of(mode), mode, 0, 0, w, h);
    }
}
