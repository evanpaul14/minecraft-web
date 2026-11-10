package web.shim;

import com.mojang.blaze3d.audio.DeviceList;
import com.mojang.blaze3d.audio.DeviceTracker;
import com.mojang.blaze3d.audio.Library;
import java.util.List;

/**
 * OpenAL device/context setup replaced by WebAudio (harness/audio.js). Only the ALC parts of Library are overridden; channels,
 * buffers and the listener go through the real game code and the AL10 redirects (org_lwjgl_openal_AL10).
 * Without WebAudio (worker, Node) {@code init} throws and SoundEngine.loadLibrary disables sound, as before.
 */
public final class com_mojang_blaze3d_audio_Library {
    private com_mojang_blaze3d_audio_Library() {}

    static final String DEVICE = "Web Audio";
    private static final DeviceList DEVICES = new DeviceList(DEVICE, List.of(DEVICE));

    // OpenAL Soft's default: 256 mono sources; vanilla splits them sqrt(n) clamped to [2, 8] streaming, the rest static.
    private static final int STREAMING = 8, STATIC = 247;

    public static DeviceTracker override_createDeviceTracker() {
        return new DeviceTracker() {
            @Override public DeviceList currentDevices() { return DEVICES; }
            @Override public void tick() {}
            @Override public void forceRefresh() {}
        };
    }

    public static void override_init(Library self, String device, DeviceList devices, boolean directional) {
        if (!WebAudio.available()) throw new IllegalStateException("Web Audio is not available here");
        int rate = WebAudio.init();
        web.shim.access.com_mojang_blaze3d_audio_Library.field_set_currentDevice(self, 1L);
        web.shim.access.com_mojang_blaze3d_audio_Library.field_set_currentDeviceName(self, DEVICE);
        web.shim.access.com_mojang_blaze3d_audio_Library.field_set_context(self, 1L);
        web.shim.access.com_mojang_blaze3d_audio_Library.field_set_supportsDisconnections(self, false);
        web.shim.access.com_mojang_blaze3d_audio_Library.field_set_staticChannels(self,
            web.shim.access.com_mojang_blaze3d_audio_Library$CountingChannelPool._new(STATIC));
        web.shim.access.com_mojang_blaze3d_audio_Library.field_set_streamingChannels(self,
            web.shim.access.com_mojang_blaze3d_audio_Library$CountingChannelPool._new(STREAMING));
        System.out.println("[audio] Web Audio initialised (" + rate + " Hz, " + STATIC + " static / " + STREAMING + " streaming channels)");
    }

    public static void override_cleanup(Library self) {
        web.shim.access.com_mojang_blaze3d_audio_Library$ChannelPool.cleanup(
            web.shim.access.com_mojang_blaze3d_audio_Library.field_get_staticChannels(self));
        web.shim.access.com_mojang_blaze3d_audio_Library$ChannelPool.cleanup(
            web.shim.access.com_mojang_blaze3d_audio_Library.field_get_streamingChannels(self));
    }

    public static boolean override_isCurrentDeviceDisconnected(Library self) { return false; }
}
