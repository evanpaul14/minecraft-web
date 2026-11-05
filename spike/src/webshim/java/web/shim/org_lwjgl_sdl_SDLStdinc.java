package web.shim;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.PointerBuffer;

/** SDL-allocated arrays are heap buffers here, so freeing is a no-op. */
public final class org_lwjgl_sdl_SDLStdinc {
    private org_lwjgl_sdl_SDLStdinc() {}

    public static void override_SDL_free(IntBuffer mem) {}
    public static void override_SDL_free(ByteBuffer mem) {}
    public static void override_SDL_free(PointerBuffer mem) {}
    public static void override_SDL_free(long mem) {}
}
