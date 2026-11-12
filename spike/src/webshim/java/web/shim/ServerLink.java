package web.shim;

import com.google.gson.JsonObject;
import java.io.File;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.server.WorldStem;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.WorldData;

/**
 * Client half of the server worker link. Replaces the integrated server start in {@code Minecraft.doWorldLoad}: the world's
 * files are written as the integrated server would have them at startup, copied to the worker, and the client then joins
 * the worker's server over a {@link WorkerConnection} like a remote server, so world generation never runs on the page thread.
 */
public final class ServerLink {
    private ServerLink() {}

    private static int generation;
    private static String motd = "";

    /** The open worker world's MOTD (the page has no IntegratedServer to ask). */
    static String motd() { return motd; }

    /** icon.png of the world being played (written on the page; the world list reads it from there), or null. */
    private static Path icon;
    static Path iconFile() { return icon != null && inWorkerWorld(Minecraft.getInstance()) ? icon : null; }
    private static boolean sentPause;

    /** True while the client plays a world served by the worker. */
    static boolean inWorkerWorld(Minecraft mc) {
        net.minecraft.client.multiplayer.ClientPacketListener listener = mc.getConnection();
        return listener != null && listener.getConnection() instanceof WorkerConnection;
    }

    /**
     * True from a 'stop' until the worker reports its server stopped. The worker's final save (level.dat, playerdata, region
     * files) is still in flight until then: a world opened in that window would be wiped in the worker while the old server
     * writes it, and the page would send its stale copies of files the final save is about to replace.
     */
    private static boolean stopPending;

    /** Leaving the world: the worker saves and stops its server (WorkerConnection.disconnect). */
    static void sendStop() {
        stopPending = true;
        WebNet.sendControl("{\"type\":\"stop\"}");
    }

    /**
     * Applies the files the worker saved (level.dat, playerdata, ...; see {@link Persist}) to the page's file system, and notes
     * when its server has stopped. Both come through the control queue in the order the worker sent them, so once 'stopped' is
     * seen every file of the final save has been applied.
     */
    static void pollWorkerFiles() {
        if (!WebNet.available()) return;
        for (int i = 0; i < 256; i++) {
            WebNet.Msg m = WebNet.pollControl();
            if (m == null) return;
            if ("ctl".equals(m.getT())) {
                String j = m.getJ();
                if (j.contains("\"type\":\"status\"") && (j.contains("\"state\":\"stopped\"") || j.contains("\"state\":\"failed\""))) stopPending = false;
                continue;
            }
            if (!"file".equals(m.getT())) continue;
            try {
                Persist.apply(m.getP(), m.getB().copyToJavaArray());
            } catch (Throwable t) {
                System.out.println("[persist] cannot apply " + m.getP() + " from the worker: " + t);
            }
        }
    }

    /** Tells the worker when the client enters or leaves a pausing screen; its server then pauses as IntegratedServer does. */
    static void syncPause(Minecraft mc, boolean inWorkerWorld) {
        boolean pause = inWorkerWorld && mc.gui.isPausing();
        if (pause == sentPause) return;
        sentPause = pause;
        JsonObject msg = new JsonObject();
        msg.addProperty("type", "pause");
        msg.addProperty("gen", generation);
        msg.addProperty("paused", pause);
        WebNet.sendControl(msg.toString());
    }

    private static int sentView = -1, sentSim = -1, sentDistGen = -1;

    /**
     * Sends the client's render / simulation distance sliders to the worker when they change (IntegratedServer reads them from
     * options every tick; the worker has no client object). The values also go out with 'start', so this only reports changes.
     */
    static void syncDistances(Minecraft mc, boolean inWorkerWorld) {
        if (!inWorkerWorld) return;
        int view = mc.options.renderDistance().get(), sim = mc.options.simulationDistance().get();
        if (view == sentView && sim == sentSim && sentDistGen == generation) return;
        sentView = view; sentSim = sim; sentDistGen = generation;
        JsonObject msg = new JsonObject();
        msg.addProperty("type", "distance");
        msg.addProperty("gen", generation);
        msg.addProperty("view", view);
        msg.addProperty("sim", sim);
        WebNet.sendControl(msg.toString());
    }

    /** An open that waits for the previous world's final save (see {@link #stopPending}); run by {@link #runDeferredOpen}. */
    private static Runnable deferredOpen;
    private static long deferredSince;

    static void openWorld(Minecraft mc, LevelStorageSource.LevelStorageAccess access, WorldStem worldStem,
                          Optional<GameRules> gameRules, boolean newWorld) {
        if (stopPending) {
            // Do not block the page (no frames would render): show "Saving world" and open once the worker has stopped.
            deferredOpen = () -> openWorld(mc, access, worldStem, gameRules, newWorld);
            deferredSince = System.currentTimeMillis();
            mc.gui.setScreen(new net.minecraft.client.gui.screens.GenericMessageScreen(
                net.minecraft.network.chat.Component.translatable("menu.savingLevel")));
            return;
        }
        mc.disconnectWithProgressScreen();
        LevelLoadTracker loadTracker = new LevelLoadTracker(newWorld ? 500L : 0L);
        mc.gui.setScreen(new LevelLoadingScreen(loadTracker, LevelLoadingScreen.Reason.OTHER));

        int gen = ++generation;
        String levelId = access.getLevelId();
        try {
            WorldData data = worldStem.worldDataAndGenSettings().data();
            motd = mc.getUser().getName() + " - " + data.getLevelName(); // as WorkerServer.initServer
            access.saveDataTag(data);
            Path root = access.getLevelPath(LevelResource.ROOT).toAbsolutePath().normalize();
            icon = access.getIconFile().orElse(root.resolve("icon.png"));
            // The integrated server would write these from memory on its first save; the worker reads them from disk.
            LevelStorageSource.writeWorldGenSettings(worldStem.registries().compositeAccess(), root, worldStem.worldDataAndGenSettings().genSettings());
            if (gameRules.isPresent()) LevelStorageSource.writeGameRules(data, root, gameRules.get());
            // The worker drops whatever it holds of this world and loads its saved region files from IndexedDB (server-worker.js)
            // before the page's files, which are the current ones for everything else.
            JsonObject begin = new JsonObject();
            begin.addProperty("type", "begin");
            begin.addProperty("root", root.toString());
            WebNet.sendControl(begin.toString());
            int files = sendTree(root);
            System.out.println("[link] sent " + files + " world files of " + root + " to the server worker");

            JsonObject start = new JsonObject();
            start.addProperty("type", "start");
            start.addProperty("gen", gen);
            start.addProperty("saves", root.getParent().toString());
            start.addProperty("level", levelId);
            start.addProperty("name", mc.getUser().getName());
            start.addProperty("uuid", mc.getUser().getProfileId().toString());
            start.addProperty("view", mc.options.renderDistance().get());
            start.addProperty("sim", mc.options.simulationDistance().get());
            WebNet.sendControl(start.toString());
        } catch (Throwable t) {
            CrashReport report = CrashReport.forThrowable(t, "Starting worker server");
            report.addCategory("Starting worker server").setDetail("Level ID", levelId);
            throw new ReportedException(report);
        } finally {
            // The worker opens its own copy; nothing on the page uses these any more.
            try { worldStem.close(); } catch (Throwable ignored) {}
            access.safeClose();
        }

        WorkerConnection connection = new WorkerConnection(PacketFlow.CLIENTBOUND, gen, false);
        connection.activate();
        connection.initiateServerboundPlayConnection("worker", 0,
            new ClientHandshakePacketListenerImpl(connection, mc, null, null, newWorld, Duration.ZERO, status -> {}, loadTracker, null));
        connection.send(new ServerboundHelloPacket(mc.getUser().getName(), mc.getUser().getProfileId()));
        web.shim.access.net_minecraft_client_Minecraft.field_set_pendingConnection(mc, connection);
        // As doWorldLoad does for the integrated server: the pause menu then offers "Save and Quit to Title" and leaving goes
        // back to the title screen, not the multiplayer list (Minecraft.disconnectFromWorld; reset by Minecraft.disconnect).
        web.shim.access.net_minecraft_client_Minecraft.field_set_isLocalServer(mc, true);
    }

    /**
     * Once per frame (Minecraft.hasSingleplayerServer, after {@link #pollWorkerFiles}): runs a deferred open when the worker has
     * stopped, or after 2 minutes without an answer (a worker that crashed mid-save never sends one).
     */
    static void runDeferredOpen() {
        if (deferredOpen == null) return;
        long waited = System.currentTimeMillis() - deferredSince;
        if (stopPending && waited < 120_000) return;
        System.out.println("[link] waited " + waited + " ms for the previous world to finish saving" + (stopPending ? " (timed out)" : ""));
        stopPending = false;
        Runnable open = deferredOpen;
        deferredOpen = null;
        open.run();
    }

    /** Sends every file under root: those in the in-memory file system and those behind FileChannel (region files, locks). */
    private static int sendTree(Path root) throws java.io.IOException {
        int n = 0;
        java.util.ArrayDeque<File> dirs = new java.util.ArrayDeque<>();
        dirs.add(root.toFile());
        while (!dirs.isEmpty()) {
            File[] entries = dirs.poll().listFiles();
            if (entries == null) continue;
            for (File f : entries) {
                if (f.isDirectory()) { dirs.add(f); continue; }
                byte[] bytes = Files.readAllBytes(java_io_File.toPath(f));
                WebNet.sendFile("vfs:" + f.getAbsolutePath(), org.teavm.jso.typedarrays.Int8Array.copyFromJavaArray(bytes));
                n++;
            }
        }
        String prefix = root.toString().endsWith("/") ? root.toString() : root + "/";
        for (String key : FileChannel.webMemoryFiles(prefix)) {
            if (key.endsWith("session.lock")) continue;
            byte[] bytes = FileChannel.webReadMemoryFile(key);
            if (bytes == null) continue;
            WebNet.sendFile("chan:" + key, org.teavm.jso.typedarrays.Int8Array.copyFromJavaArray(bytes));
            n++;
        }
        return n;
    }
}
