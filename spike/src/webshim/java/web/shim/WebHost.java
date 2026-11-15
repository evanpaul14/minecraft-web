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
        MOUSE_DOWN = 1025, MOUSE_UP = 1026, MOUSE_WHEEL = 1027, DROP_FILE = 4096, DROP_COMPLETE = 4099,
        /** Not SDL: the page's "Import pack" button (bytes in {@link #takeFile}, file name in s). */
        IMPORT_PACK = 0x7001,
        /** Not SDL: the page's "Skin" button (normalised 64x64 RGBA bytes via takeFile, i2: 0 wide, 1 slim, 2 remove the custom skin). */
        IMPORT_SKIN = 0x7002;

    /** Bytes of a dropped or imported file (event i1); each id can be taken once. */
    @JSBody(params = "id", script = "return mcwebHost.takeFile(id);") public static native Int8Array takeFile(int id);

    /** requestAnimationFrame ticks so far (web-host.js); VSync waits for it to change. */
    @JSBody(script = "return mcwebHost.rafCount | 0;")
    public static native int rafCount();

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
    /** Starts an async copy of a texture region to the CPU; returns a ticket, or -1 when there is no GPU. */
    @JSBody(params = {"id", "mip", "x", "y", "w", "h", "bpp"}, script = "return mcwebHost.texReadback(id, mip, x, y, w, h, bpp);")
    public static native int texReadback(int id, int mip, int x, int y, int w, int h, int bpp);
    /** 0 in flight, 1 ready, -1 failed. */
    @JSBody(params = "t", script = "return mcwebHost.readbackState(t);") public static native int readbackState(int t);
    /** Tightly packed rows (w * bpp each); forgets the ticket. */
    @JSBody(params = "t", script = "return mcwebHost.readbackTake(t);") public static native Int8Array readbackTake(int t);
    /** Hands a finished screenshot (PNG bytes) to the page: download / gallery. */
    @JSBody(params = {"name", "png"}, script = "if (mcwebHost.onScreenshot) mcwebHost.onScreenshot(name, png);")
    public static native void screenshotSaved(String name, Int8Array png);
    /** Draws the texture over the acquired surface texture (stretched to fit). */
    @JSBody(params = "id", script = "mcwebHost.surfaceBlit(id);") public static native void surfaceBlit(int id);


    // Buffers, samplers, pipelines and render passes (see web-host.js). Ids are host handles; -1 means no GPU.
    @JSBody(params = {"size", "label"}, script = "return mcwebHost.bufCreate(size, label);") public static native int bufCreate(int size, String label);
    @JSBody(params = {"id", "offset", "data"}, script = "mcwebHost.bufWrite(id, offset, data);") public static native void bufWrite(int id, int offset, Int8Array data);
    @JSBody(params = {"src", "so", "dst", "dof", "n"}, script = "mcwebHost.bufCopy(src, so, dst, dof, n);") public static native void bufCopy(int src, int so, int dst, int dof, int n);
    @JSBody(params = "id", script = "mcwebHost.bufDestroy(id);") public static native void bufDestroy(int id);
    @JSBody(params = {"u", "v", "min", "mag", "aniso", "maxLod"}, script = "return mcwebHost.samplerGet(u, v, min, mag, aniso, maxLod);")
    public static native String samplerGet(String u, String v, String min, String mag, int aniso, double maxLod);
    /** Clears a rectangle of one mip (w/h of -1: the whole mip). */
    @JSBody(params = {"id", "mip", "r", "g", "b", "a", "isDepth", "depth", "x", "y", "w", "h"}, script = "mcwebHost.texClear(id, mip, r, g, b, a, isDepth, depth, x, y, w, h);")
    public static native void texClear(int id, int mip, double r, double g, double b, double a, boolean isDepth, double depth, int x, int y, int w, int h);
    @JSBody(params = {"src", "dst", "mip", "sx", "sy", "dx", "dy", "w", "h"}, script = "mcwebHost.texCopy(src, dst, mip, sx, sy, dx, dy, w, h);")
    public static native void texCopy(int src, int dst, int mip, int sx, int sy, int dx, int dy, int w, int h);
    @JSBody(params = {"id", "mip", "layer", "x", "y", "w", "h", "bpr", "data"}, script = "mcwebHost.texUploadRegion(id, mip, layer, x, y, w, h, bpr, data);")
    public static native void texUploadRegion(int id, int mip, int layer, int x, int y, int w, int h, int bytesPerRow, Int8Array data);
    @JSBody(params = "json", script = "return mcwebHost.pipeCreate(json);") public static native int pipeCreate(String json);
    @JSBody(params = "json", script = "mcwebHost.passBegin(json);") public static native void passBegin(String json);
    @JSBody(script = "mcwebHost.passEnd();") public static native void passEnd();
    @JSBody(params = "id", script = "mcwebHost.passSetPipeline(id);") public static native void passSetPipeline(int id);
    @JSBody(params = {"b", "id", "offset", "size"}, script = "mcwebHost.passBindBuffer(b, id, offset, size);") public static native void passBindBuffer(int b, int id, int offset, int size);
    @JSBody(params = {"b", "tex", "mip", "n", "sampler"}, script = "mcwebHost.passBindTexture(b, tex, mip, n, sampler);")
    public static native void passBindTexture(int b, int tex, int mip, int n, String sampler);
    @JSBody(params = {"slot", "id", "offset", "size"}, script = "mcwebHost.passSetVertex(slot, id, offset, size);") public static native void passSetVertex(int slot, int id, int offset, int size);
    @JSBody(params = {"id", "bytes"}, script = "mcwebHost.passSetIndex(id, bytes);") public static native void passSetIndex(int id, int bytes);
    @JSBody(params = {"x", "y", "w", "h"}, script = "mcwebHost.passScissor(x, y, w, h);") public static native void passScissor(int x, int y, int w, int h);
    @JSBody(script = "mcwebHost.passScissorOff();") public static native void passScissorOff();
    @JSBody(params = {"count", "instances", "first", "base", "firstInstance"}, script = "mcwebHost.passDrawIndexed(count, instances, first, base, firstInstance);")
    public static native void passDrawIndexed(int count, int instances, int first, int base, int firstInstance);
    @JSBody(params = {"count", "instances", "first", "firstInstance"}, script = "mcwebHost.passDraw(count, instances, first, firstInstance);")
    public static native void passDraw(int count, int instances, int first, int firstInstance);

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
    /** False when the browser cannot even be asked (no user activation); see web-host.js setFullscreen. */
    @JSBody(params = "on", script = "return mcwebHost.setFullscreen(on) !== false;") public static native boolean setFullscreen(boolean on);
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
