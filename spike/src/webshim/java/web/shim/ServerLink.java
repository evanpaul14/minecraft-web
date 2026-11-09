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
    private static boolean sentPause;

    /** True while the client plays a world served by the worker. */
    static boolean inWorkerWorld(Minecraft mc) {
        net.minecraft.client.multiplayer.ClientPacketListener listener = mc.getConnection();
        return listener != null && listener.getConnection() instanceof WorkerConnection;
    }

    /** Applies the files the worker saved (level.dat, playerdata, ...; see {@link Persist}) to the page's file system. */
    static void pollWorkerFiles() {
        if (!WebNet.available()) return;
        for (int i = 0; i < 256; i++) {
            WebNet.Msg m = WebNet.pollControl();
            if (m == null) return;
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

    static void openWorld(Minecraft mc, LevelStorageSource.LevelStorageAccess access, WorldStem worldStem,
                          Optional<GameRules> gameRules, boolean newWorld) {
        mc.disconnectWithProgressScreen();
        LevelLoadTracker loadTracker = new LevelLoadTracker(newWorld ? 500L : 0L);
        mc.gui.setScreen(new LevelLoadingScreen(loadTracker, LevelLoadingScreen.Reason.OTHER));

        int gen = ++generation;
        String levelId = access.getLevelId();
        try {
            WorldData data = worldStem.worldDataAndGenSettings().data();
            access.saveDataTag(data);
            Path root = access.getLevelPath(LevelResource.ROOT).toAbsolutePath().normalize();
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
