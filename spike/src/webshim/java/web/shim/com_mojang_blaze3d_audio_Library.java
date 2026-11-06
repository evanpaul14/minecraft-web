package web.shim;

import com.mojang.blaze3d.audio.DeviceList;
import com.mojang.blaze3d.audio.DeviceTracker;
import com.mojang.blaze3d.audio.Library;

/**
 * Phase 5 placeholder: OpenAL does not exist in the browser yet. The device tracker reports no devices and
 * {@code Library.init} fails with a RuntimeException, which SoundEngine.loadLibrary catches (the game runs without sound).
 */
public final class com_mojang_blaze3d_audio_Library {
    private com_mojang_blaze3d_audio_Library() {}

    public static DeviceTracker override_createDeviceTracker() {
        return new DeviceTracker() {
            @Override public DeviceList currentDevices() { return DeviceList.EMPTY; }
            @Override public void tick() {}
            @Override public void forceRefresh() {}
        };
    }

    public static void override_init(Library self, String device, DeviceList devices, boolean directional) {
        throw new IllegalStateException("audio is not available on the web yet");
    }
}
