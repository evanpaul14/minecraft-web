package web.shim;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSObject;
import org.teavm.jso.JSProperty;
import org.teavm.jso.typedarrays.Int8Array;

/**
 * Java view of the host page's window/input object, {@code globalThis.mcwebHost} (see harness/web-host.js). Everything the
 * SDL layer used to do natively (window state, pointer lock, clipboard, event queue) lives behind this class.
 */
public final class WebHost {
    private WebHost() {}

    /** One queued input/window event; {@code t} is the SDL event type so game-side switch tables stay recognisable. */
    public interface Event extends JSObject {
        @JSProperty int getT();
        @JSProperty int getI1();
        @JSProperty int getI2();
        @JSProperty int getI3();
        @JSProperty double getF1();
        @JSProperty double getF2();
        @JSProperty double getF3();
        @JSProperty double getF4();
        @JSProperty String getS();
    }

    // SDL event types (SDL3) used by the queue.
    public static final int QUIT = 256, TERMINATING = 257, WIN_MOVED = 517, WIN_RESIZED = 518, WIN_PIXEL_SIZE = 519,
        WIN_MINIMIZED = 521, WIN_MAXIMIZED = 522, WIN_RESTORED = 523, WIN_MOUSE_ENTER = 524, WIN_MOUSE_LEAVE = 525,
        WIN_FOCUS_GAINED = 526, WIN_FOCUS_LOST = 527, WIN_CLOSE = 528, WIN_DISPLAY_SCALE = 531, WIN_ENTER_FS = 535,
        WIN_LEAVE_FS = 536, KEY_DOWN = 768, KEY_UP = 769, TEXT_EDITING = 770, TEXT_INPUT = 771, MOUSE_MOTION = 1024,
        MOUSE_DOWN = 1025, MOUSE_UP = 1026, MOUSE_WHEEL = 1027;

    @JSBody(params = {"w", "h", "mode"}, script = "mcwebHost.surfaceConfigure(w, h, mode);")
    public static native void surfaceConfigure(int w, int h, int mode);
    @JSBody(script = "mcwebHost.surfaceAcquire();") public static native void surfaceAcquire();
    @JSBody(script = "mcwebHost.surfacePresent();") public static native void surfacePresent();

    // GPU mirror: textures live in a host-side handle table; Java keeps the CPU bytes as the source of truth and uploads when dirty.
    /** Creates a GPUTexture for the format (a WebGPU format name); returns a handle, or -1 when there is no GPU or no such format. */
    @JSBody(params = {"fmt", "w", "h", "layers", "mips", "label"}, script = "return mcwebHost.texCreate(fmt, w, h, layers, mips, label);")
    public static native int texCreate(String fmt, int w, int h, int layers, int mips, String label);
    @JSBody(params = {"id", "mip", "w", "h", "layers", "bytesPerRow", "data"}, script = "mcwebHost.texUpload(id, mip, w, h, layers, bytesPerRow, data);")
    public static native void texUpload(int id, int mip, int w, int h, int layers, int bytesPerRow, Int8Array data);
    @JSBody(params = "id", script = "mcwebHost.texDestroy(id);") public static native void texDestroy(int id);
    /** Draws the texture over the acquired surface texture (stretched to fit). */
    @JSBody(params = "id", script = "mcwebHost.surfaceBlit(id);") public static native void surfaceBlit(int id);

    @JSBody(script = "return mcwebHost.poll();") public static native Event poll();
    @JSBody(script = "mcwebHost.flushInput();") public static native void flushInput();

    @JSBody(params = {"w", "h", "title"}, script = "mcwebHost.createWindow(w, h, title);")
    public static native void createWindow(int w, int h, String title);
    @JSBody(script = "return mcwebHost.width;") public static native int width();
    @JSBody(script = "return mcwebHost.height;") public static native int height();
    @JSBody(script = "return mcwebHost.x;") public static native int x();
    @JSBody(script = "return mcwebHost.y;") public static native int y();
    @JSBody(script = "return Math.round(mcwebHost.width * mcwebHost.dpr);") public static native int framebufferWidth();
    @JSBody(script = "return Math.round(mcwebHost.height * mcwebHost.dpr);") public static native int framebufferHeight();
    @JSBody(script = "return mcwebHost.dpr;") public static native float pixelDensity();
    @JSBody(script = "return mcwebHost.screenW;") public static native int screenWidth();
    @JSBody(script = "return mcwebHost.screenH;") public static native int screenHeight();
    @JSBody(script = "return mcwebHost.refreshRate;") public static native int refreshRate();
    @JSBody(params = "t", script = "mcwebHost.setTitle(t);") public static native void setTitle(String t);
    @JSBody(params = {"w", "h"}, script = "mcwebHost.setSize(w, h);") public static native void setSize(int w, int h);
    @JSBody(params = {"x", "y"}, script = "mcwebHost.setPosition(x, y);") public static native void setPosition(int x, int y);
    @JSBody(params = "on", script = "mcwebHost.setFullscreen(on);") public static native void setFullscreen(boolean on);
    @JSBody(script = "return mcwebHost.fullscreen;") public static native boolean isFullscreen();
    @JSBody(params = "on", script = "mcwebHost.setMouseGrab(on);") public static native void setMouseGrab(boolean on);
    @JSBody(params = "on", script = "mcwebHost.setRelativeMouse(on);") public static native void setRelativeMouse(boolean on);
    @JSBody(params = {"x", "y"}, script = "mcwebHost.warpMouse(x, y);") public static native void warpMouse(float x, float y);
    @JSBody(script = "return mcwebHost.mouseX;") public static native float mouseX();
    @JSBody(script = "return mcwebHost.mouseY;") public static native float mouseY();
    @JSBody(script = "return mcwebHost.mods;") public static native int mods();
    @JSBody(params = "sc", script = "return mcwebHost.keyDown(sc);") public static native boolean keyDown(int sc);
    @JSBody(params = "on", script = "mcwebHost.setTextInput(on);") public static native void setTextInput(boolean on);
    @JSBody(params = "id", script = "mcwebHost.setCursor(id);") public static native void setCursor(int id);
    @JSBody(script = "return mcwebHost.clipboard;") public static native String clipboard();
    @JSBody(params = "s", script = "mcwebHost.setClipboard(s);") public static native void setClipboard(String s);
    @JSBody(params = "u", script = "mcwebHost.openUrl(u);") public static native void openUrl(String u);
    @JSBody(script = "return Math.round(performance.now() * 1e6);") public static native double nowNs();
}
