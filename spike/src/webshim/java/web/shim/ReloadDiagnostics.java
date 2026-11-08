package web.shim;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.teavm.jso.JSBody;

/**
 * Reports the game's state every few seconds of frames (current overlay and screen, reload progress, listeners still running).
 * Off unless the host sets {@code globalThis.mcwebDiagnostics} (node harness: {@code MCWEB_DIAG=1}).
 */
public final class ReloadDiagnostics {
    private ReloadDiagnostics() {}

    private static final List<String> NAMES = new ArrayList<>();
    private static final List<CompletableFuture<?>> FUTURES = new ArrayList<>();
    private static int frames;

    @JSBody(script = "return !!globalThis.mcwebDiagnostics;")
    private static native boolean enabled();
    private static Boolean on;
    private static net.minecraft.server.packs.resources.ReloadInstance instance;

    static synchronized void trackInstance(net.minecraft.server.packs.resources.ReloadInstance ri) { instance = ri; }

    static synchronized void track(String name, CompletableFuture<?> f) { NAMES.add(name); FUTURES.add(f); }

    /** Called once per presented frame. */
    public static synchronized void frame() {
        if (on == null) on = enabled();
        if (!on) return;
        ++frames;
        if (frames % 300 == 0) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.client.gui.screens.Screen screen = mc == null || mc.gui == null ? null : mc.gui.screen();
            System.out.println("[diag] frame " + frames + " millis=" + net.minecraft.util.Util.getMillis() + " nanos=" + System.nanoTime()
                + " overlay=" + (mc == null || mc.gui == null || mc.gui.overlay() == null ? "null" : mc.gui.overlay().getClass().getName())
                + " screen=" + (screen == null ? "null" : screen.getClass().getName())
                + " active=" + (mc != null && mc.isWindowActive())
                + " win=" + (mc == null ? "?" : mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight()
                    + " screen=" + mc.getWindow().getScreenWidth() + "x" + mc.getWindow().getScreenHeight()
                    + " gui=" + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight()
                    + " mouse=" + mc.mouseHandler.xpos() + "," + mc.mouseHandler.ypos()
                    + " scaled=" + mc.mouseHandler.getScaledXPos(mc.getWindow()) + "," + mc.mouseHandler.getScaledYPos(mc.getWindow()))
                + (instance == null ? " reload=none" : " reload.done=" + instance.isDone() + " progress=" + instance.getActualProgress()));
        }
        if (frames % 300 == 0) {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            net.minecraft.server.MinecraftServer srv = mc == null ? null : mc.getSingleplayerServer();
            if (srv != null) {
                StringBuilder sb = new StringBuilder("[diag] server pending=" + srv.getPendingTasksCount() + " running=" + srv.isRunning());
                try {
                    for (net.minecraft.server.level.ServerLevel l : srv.getAllLevels()) {
                        net.minecraft.server.level.ServerChunkCache cc = l.getChunkSource();
                        sb.append(" | ").append(l.dimension().identifier()).append(" loaded=").append(cc.getLoadedChunksCount())
                            .append(" cc.pending=").append(cc.getPendingTasksCount()).append(" stats=").append(cc.gatherStats());
                    }
                } catch (Throwable t) { sb.append(" err=").append(t); }
                System.out.println(sb);
            }
        }
        if (frames % 300 == 0) {
            try {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                net.minecraft.client.multiplayer.ClientLevel lvl = mc.level;
                System.out.println("[diag] client level=" + (lvl != null) + " player=" + (mc.player != null)
                    + " chunks=" + (lvl == null ? -1 : lvl.getChunkSource().getLoadedChunksCount()));
            } catch (Throwable e) { System.out.println("[diag] client err=" + e); }
        }
        if (frames % 300 != 0 || NAMES.isEmpty()) return;
        StringBuilder pending = new StringBuilder();
        int done = 0;
        for (int i = 0; i < NAMES.size(); i++) {
            if (FUTURES.get(i).isDone()) done++;
            else pending.append(' ').append(NAMES.get(i));
        }
        System.out.println("[reload] frame " + frames + ": " + done + "/" + NAMES.size() + " listeners done; pending:" + (pending.length() == 0 ? " none" : pending));
        if (done == NAMES.size()) { NAMES.clear(); FUTURES.clear(); }
    }
}
