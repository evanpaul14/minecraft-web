package web.shim;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.input.PreeditEvent;
import web.shim.access.com_mojang_blaze3d_platform_Window;

/**
 * Replaces the SDL event pump: events come from the host page's queue (already in SDL's numbering for types, scancodes,
 * keycodes, modifiers and buttons) and are delivered to the same game handlers the SDL path calls, on the same thread
 * hand-off (Minecraft.execute). The SDL_Event struct is never created.
 */
public final class com_mojang_blaze3d_platform_SDLEventHandler {
    private com_mojang_blaze3d_platform_SDLEventHandler() {}

    private static final int KEY_PRESS = 1, KEY_RELEASE = 0, KEY_REPEAT = -1;
    /** Dropped files land here (not persisted); the screen that takes them copies what it keeps. */
    private static final String DROP_DIR = "/tmp/mcweb-drop";
    private static final java.util.ArrayList<String> DROPPED = new java.util.ArrayList<>();

    public static void override_flushInputEvents(Object self) { WebHost.flushInput(); }

    public static void override_pumpEvents(Object self) {
        WebHost.flushInput();
        override_pollEvents(self);
    }

    public static void override_pollEvents(Object self) {
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        long handle = window.handle();
        for (WebHost.Event e = WebHost.poll(); e != null; e = WebHost.poll()) {
            switch (e.getT()) {
                case WebHost.KEY_DOWN:
                case WebHost.KEY_UP: {
                    int action = e.getT() == WebHost.KEY_UP ? KEY_RELEASE : e.getI3() != 0 ? KEY_REPEAT : KEY_PRESS;
                    KeyEvent key = new KeyEvent(e.getI1(), e.getI2(), (int) e.getF1());
                    mc.execute(() -> mc.keyboardHandler.keyPress(handle, action, key));
                    break;
                }
                case WebHost.TEXT_INPUT: {
                    String text = e.getS();
                    if (text != null) mc.execute(() -> mc.keyboardHandler.textInput(handle, text));
                    break;
                }
                case WebHost.TEXT_EDITING: {
                    PreeditEvent edit = PreeditEvent.fromSdlTextEditing(e.getS(), e.getI1(), e.getI2());
                    mc.execute(() -> mc.keyboardHandler.textEditing(handle, edit));
                    break;
                }
                case WebHost.MOUSE_MOTION: {
                    double x = e.getF1(), y = e.getF2(), dx = e.getF3(), dy = e.getF4();
                    mc.execute(() -> mc.mouseHandler.onMove(handle, x, y, dx, dy));
                    break;
                }
                case WebHost.MOUSE_DOWN:
                case WebHost.MOUSE_UP: {
                    int action = e.getT() == WebHost.MOUSE_DOWN ? 1 : 0;
                    MouseButtonInfo button = new MouseButtonInfo(e.getI1(), WebHost.mods());
                    mc.execute(() -> {
                        try { mc.mouseHandler.onButton(handle, button, action); }
                        catch (Throwable t) { // surfaces the real cause of a "mouseClicked event handler" crash (the stack is not symbolized)
                            for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) System.out.println("[click-crash] " + c.getClass().getName() + ": " + c.getMessage());
                            throw t;
                        }
                    });
                    break;
                }
                case WebHost.MOUSE_WHEEL: {
                    double sx = e.getF1(), sy = e.getF2();
                    // Same shift-inverts-axis quirk as the SDL path (vertical wheel + shift = horizontal scroll).
                    boolean swap = InputQuirks.SHIFT_INVERTS_SCROLL_AXIS && sx == 0.0 && sy != 0.0 && (WebHost.mods() & 0x3) != 0;
                    double dx = swap ? sy : sx;
                    double dy = swap ? 0.0 : sy;
                    mc.execute(() -> mc.mouseHandler.onScroll(handle, dx, dy));
                    break;
                }
                case WebHost.DROP_FILE: {
                    java.nio.file.Path p = WebFiles.receive(DROP_DIR, e.getS(), e.getI1());
                    if (p != null) DROPPED.add(p.toString());
                    break;
                }
                case WebHost.DROP_COMPLETE: {
                    if (DROPPED.isEmpty()) break;
                    java.util.List<String> paths = java.util.List.copyOf(DROPPED);
                    DROPPED.clear();
                    mc.execute(() -> mc.mouseHandler.onDrop(handle, paths));
                    break;
                }
                case WebHost.IMPORT_PACK: {
                    java.nio.file.Path p = WebFiles.receive(WebFiles.RESOURCE_PACKS,e.getS(), e.getI1());
                    if (p != null) System.out.println("[packs] imported " + p);
                    // The screen has no folder watcher on the web: refresh it so the new pack shows at once.
                    if (p != null) mc.execute(() -> {
                        if (mc.gui.screen() instanceof net.minecraft.client.gui.screens.packs.PackSelectionScreen s)
                            web.shim.access.net_minecraft_client_gui_screens_packs_PackSelectionScreen.reload(s);
                    });
                    break;
                }
                case WebHost.IMPORT_SKIN: {
                    try {
                        java.nio.file.Path png = java.nio.file.Path.of(net_minecraft_client_resources_SkinManager.CUSTOM_SKIN),
                            slim = java.nio.file.Path.of(net_minecraft_client_resources_SkinManager.CUSTOM_SLIM);
                        if (e.getI2() == 2) {
                            java.nio.file.Files.deleteIfExists(png);
                            java.nio.file.Files.deleteIfExists(slim);
                        } else {
                            byte[] bytes = WebHost.takeFile(e.getI1()).copyToJavaArray();
                            try { java.nio.file.Files.createDirectories(png.getParent()); } catch (java.nio.file.FileAlreadyExistsException ignored) {}
                            if (e.getI2() == 1) java.nio.file.Files.write(slim, new byte[] { 1 }); else java.nio.file.Files.deleteIfExists(slim);
                            java.nio.file.Files.write(png, bytes);
                        }
                        net_minecraft_client_resources_SkinManager.customSkinChanged();
                        System.out.println("[skin] custom skin " + (e.getI2() == 2 ? "removed" : "imported"));
                    } catch (Exception ex) {
                        System.out.println("[skin] import failed: " + ex);
                    }
                    break;
                }
                default:
                    windowEvent(mc, window, e);
            }
        }
    }

    private static void windowEvent(Minecraft mc, Window window, WebHost.Event e) {
        switch (e.getT()) {
            case WebHost.WIN_MOVED: com_mojang_blaze3d_platform_Window.onMove(window, e.getI1(), e.getI2()); break;
            case WebHost.WIN_RESIZED: com_mojang_blaze3d_platform_Window.onResize(window, e.getI1(), e.getI2()); break;
            case WebHost.WIN_PIXEL_SIZE: com_mojang_blaze3d_platform_Window.onFramebufferResize(window, e.getI1(), e.getI2()); break;
            case WebHost.WIN_FOCUS_GAINED: com_mojang_blaze3d_platform_Window.onFocus(window, true); break;
            case WebHost.WIN_FOCUS_LOST: com_mojang_blaze3d_platform_Window.onFocus(window, false); break;
            case WebHost.WIN_MINIMIZED: com_mojang_blaze3d_platform_Window.onIconified(window, true); break;
            case WebHost.WIN_MAXIMIZED:
            case WebHost.WIN_RESTORED: com_mojang_blaze3d_platform_Window.onIconified(window, false); break;
            case WebHost.WIN_MOUSE_ENTER:
            case WebHost.WIN_MOUSE_LEAVE: mc.cursorEntered(); break;
            case WebHost.WIN_DISPLAY_SCALE: mc.framebufferSizeChanged(); break;
            case WebHost.WIN_ENTER_FS:
            case WebHost.WIN_LEAVE_FS: com_mojang_blaze3d_platform_Window.updateFullscreenState(window); break;
            case WebHost.QUIT:
            case WebHost.WIN_CLOSE: com_mojang_blaze3d_platform_Window.onQuitRequested(window); break;
            case WebHost.TERMINATING: com_mojang_blaze3d_platform_Window.requestClose(window); break;
            default: break;
        }
    }
}
