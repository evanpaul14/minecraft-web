package web.shim;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.services.MinecraftServicesDiscoveryService;
import com.mojang.serialization.Dynamic;
import java.io.File;
import java.net.Proxy;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.SharedConstants;
import net.minecraft.util.Util;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.progress.LoggingLevelLoadListener;
import net.minecraft.server.network.MemoryServerHandshakePacketListenerImpl;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelDataAndDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * Entry point of the server worker (harness/server-worker.js runs the same wasm with {@code --mcweb-server}). Boots the game's
 * registries, then serves one world at a time: it receives the world files and a 'start' message from the page, loads the world
 * as the client's "open world" flow does, runs a {@link WorkerServer}, and attaches the page's {@link WorkerConnection}.
 */
public final class ServerWorker {
    private ServerWorker() {}

    public static void main(String[] args) throws Exception {
        long t0 = System.currentTimeMillis();
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        DataFixers.getDataFixer();
        System.out.println("[worker] bootstrap done in " + (System.currentTimeMillis() - t0) + " ms");
        status("ready", null);
        Services services = Services.create(MinecraftServicesDiscoveryService.create(Proxy.NO_PROXY, false), new File("/game"));

        MinecraftServer server = null;
        int serverGen = -1;
        long lastFlush = System.currentTimeMillis();
        while (true) {
            WebNet.Msg m = WebNet.pollControl();
            if (m == null) {
                if (server != null && server.isShutdown()) { Persist.flushChannels(); server = null; status("stopped", null); }
                // Chunk writes can land after saveEverything returns (IO worker): push dirty region files now and then.
                long now = System.currentTimeMillis();
                if (now - lastFlush > 10_000) { lastFlush = now; Persist.flushChannels(); }
                Thread.sleep(20);
                continue;
            }
            if ("file".equals(m.getT())) { byte[] fb = m.getB().copyToJavaArray(); Persist.verifyCopy(m.getP(), m.getB(), fb); Persist.apply(m.getP(), fb); continue; }
            JsonObject ctl = JsonParser.parseString(m.getJ()).getAsJsonObject();
            String type = ctl.get("type").getAsString();
            if ("pause".equals(type)) {
                if (server instanceof WorkerServer ws && ctl.get("gen").getAsInt() == serverGen) ws.setClientPaused(ctl.get("paused").getAsBoolean());
            } else if ("distance".equals(type)) {
                // The client's render / simulation distance sliders (ServerLink.syncDistances), as IntegratedServer follows them.
                if (server instanceof WorkerServer ws && ctl.get("gen").getAsInt() == serverGen) ws.setClientDistances(ctl.get("view").getAsInt(), ctl.get("sim").getAsInt());
            } else if ("begin".equals(type)) {
                // Files of this world follow: first its saved files from IndexedDB, then the page's (server-worker.js).
                Persist.wipe(ctl.get("root").getAsString());
            } else if ("stop".equals(type)) {
                // The page waits for 'stopped' before it opens a world (ServerLink.stopPending): answer even with no server.
                if (server != null) server.halt(false); else status("stopped", null);
            } else if ("start".equals(type)) {
                if (server != null) {
                    server.halt(false);
                    while (!server.isShutdown()) Thread.sleep(20);
                }
                try {
                    serverGen = ctl.get("gen").getAsInt();
                    server = start(ctl, services);
                } catch (Throwable t) {
                    System.out.println("[worker] failed to start the world: " + t);
                    t.printStackTrace();
                    status("failed", String.valueOf(t));
                    server = null;
                }
            }
        }
    }

    private static void status(String state, String detail) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "status");
        o.addProperty("state", state);
        if (detail != null) o.addProperty("detail", detail);
        WebNet.sendControl(o.toString());
    }

    private static MinecraftServer start(JsonObject ctl, Services services) throws Exception {
        long t0 = System.currentTimeMillis();
        int gen = ctl.get("gen").getAsInt();
        String levelId = ctl.get("level").getAsString();
        GameProfile owner = new GameProfile(UUID.fromString(ctl.get("uuid").getAsString()), ctl.get("name").getAsString());

        LevelStorageSource source = LevelStorageSource.createDefault(Path.of(ctl.get("saves").getAsString()));
        LevelStorageSource.LevelStorageAccess access = source.validateAndCreateAccess(levelId);
        Dynamic<?> unfixed = access.getUnfixedDataTag(false);
        Dynamic<?> levelDataTag = DataFixTypes.LEVEL.updateToCurrentVersion(DataFixers.getDataFixer(), unfixed, NbtUtils.getDataVersion(unfixed));
        PackRepository packRepository = ServerPacksSource.createPackRepository(access);
        WorldLoader.InitConfig config = new WorldLoader.InitConfig(LevelStorageSource.getPackConfig(levelDataTag, packRepository, false),
            Commands.CommandSelection.INTEGRATED, LevelBasedPermissionSet.GAMEMASTER);

        ArrayDeque<Runnable> mainTasks = new ArrayDeque<>();
        CompletableFuture<WorldStem> load = WorldLoader.load(config, context -> {
            Registry<LevelStem> datapackDimensions = context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM);
            LevelDataAndDimensions data = LevelStorageSource.getLevelDataAndDimensions(
                access, levelDataTag, context.dataConfiguration(), datapackDimensions, context.datapackWorldRegistries());
            return new WorldLoader.DataLoadOutput<>(data.worldDataAndGenSettings(), data.dimensions().dimensionsRegistryAccess());
        }, WorldStem::new, Util.backgroundExecutor(), mainTasks::add);
        while (!load.isDone()) {
            Runnable r = mainTasks.poll();
            if (r != null) r.run(); else Thread.sleep(1);
        }
        WorldStem worldStem = load.get();
        System.out.println("[worker] world data for '" + levelId + "' loaded in " + (System.currentTimeMillis() - t0) + " ms");

        int view = ctl.has("view") ? ctl.get("view").getAsInt() : WorkerServer.DEFAULT_VIEW_DISTANCE;
        int sim = ctl.has("sim") ? ctl.get("sim").getAsInt() : WorkerServer.DEFAULT_SIMULATION_DISTANCE;
        WorkerServer server = MinecraftServer.spin(thread -> new WorkerServer(thread, access, packRepository, worldStem, services,
            LoggingLevelLoadListener.forSingleplayer(), owner, view, sim));

        // The page has already sent the handshake and hello; they wait in the JS queue until this connection ticks.
        WorkerConnection connection = new WorkerConnection(PacketFlow.SERVERBOUND, gen, true);
        connection.setListenerForServerboundHandshake(new MemoryServerHandshakePacketListenerImpl(server, connection));
        connection.activate();
        java.util.List<net.minecraft.network.Connection> connections = server.getConnection().getConnections();
        synchronized (connections) { connections.add(connection); }
        status("started", levelId);
        return server;
    }
}
