package web.shim;

import com.mojang.authlib.GameProfile;
import java.net.Proxy;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.SharedConstants;
import net.minecraft.SystemReport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.Services;
import net.minecraft.server.WorldStem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.server.level.progress.LevelLoadListener;
import net.minecraft.server.notifications.NotificationManager;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.debugchart.LocalSampleLogger;
import net.minecraft.util.debugchart.SampleLogger;
import net.minecraft.util.debugchart.TpsDebugDimensions;
import net.minecraft.world.level.storage.LevelStorageSource;

/**
 * The singleplayer server as it runs in the server worker: IntegratedServer without the Minecraft client object (the client
 * lives in another wasm instance). One owner, offline mode, no LAN publishing; the owner gets the integrated server's
 * permissions and is exempt from keep-alive timeouts, which matters while the page is busy loading.
 */
public final class WorkerServer extends MinecraftServer {
    /** Used when the page sends no distances (as vanilla, at least 2: IntegratedServer.tickServer). */
    static final int DEFAULT_VIEW_DISTANCE = 12, DEFAULT_SIMULATION_DISTANCE = 6;

    private final LocalSampleLogger tickTimeLogger = new LocalSampleLogger(TpsDebugDimensions.values().length);

    public WorkerServer(Thread thread, LevelStorageSource.LevelStorageAccess access, PackRepository packRepository, WorldStem worldStem,
                        Services services, LevelLoadListener loadListener, GameProfile owner, int viewDistance, int simulationDistance) {
        super(thread, access, packRepository, worldStem, Optional.empty(), Proxy.NO_PROXY, DataFixers.getDataFixer(), services, loadListener,
            false, new NotificationManager());
        setSingleplayerProfile(owner);
        PlayerList players = new PlayerList(this, registries(), playerDataStorage, notificationManager()) {};
        // The client's sliders, as IntegratedServer reads them from options (ServerLink sends them with 'start' and on change).
        wantView = Math.max(2, viewDistance);
        wantSim = Math.max(2, simulationDistance);
        players.setViewDistance(wantView);
        players.setSimulationDistance(wantSim);
        setPlayerList(players);
        // Background fibers (world generation) yield only while the server needs the CPU, so spare CPU goes to world generation.
        java.util.concurrent.WebBackgroundExecutor.setServerDue(this::needsCpu);
    }

    /**
     * True while the server thread has work: a tick is due (it is not running one), or tasks are queued for it (its own, or a
     * level's chunk-system queue: generation results, ticket updates). A tick blocked on chunk loading waits through many
     * such hand-offs; when the worldgen fiber yielded only 1 ms per heavy task, each hand-off cost a ~1.5 s fill and the
     * first tick after the join took 41-76 s (runs pace1-pace5).
     */
    private boolean needsCpu() {
        if (paused) return false;
        if (!inTick && net.minecraft.util.Util.getNanos() >= getNextTickTime()) return true;
        if (getPendingTasksCount() > 0) return true;
        for (net.minecraft.server.level.ServerLevel level : getAllLevels()) {
            if (web.shim.access.net_minecraft_server_level_ServerChunkCache.field_get_mainThreadProcessor(level.getChunkSource())
                .getPendingTasksCount() > 0) return true;
        }
        return false;
    }

    @Override
    protected boolean initServer() {
        System.out.println("[worker] starting server version " + SharedConstants.getCurrentVersion().name());
        setUsesAuthentication(false);
        loadLevel();
        GameProfile host = getSingleplayerProfile();
        String levelName = getWorldData().getLevelName();
        setMotd(host != null ? host.name() + " - " + levelName : levelName);
        saveEverything(false, true, true);
        return true;
    }

    /** Autosave, pause and stop saves do not force region files (flush=false); persist what they wrote (see {@link Persist}). */
    @Override
    public boolean saveEverything(boolean suppressLog, boolean flush, boolean force) {
        boolean ok = super.saveEverything(suppressLog, flush, force);
        Persist.flushChannels();
        return ok;
    }

    /** Set from the page (pause screen open); see ServerLink.syncPause. */
    private volatile boolean clientPaused;
    private boolean paused;
    private volatile boolean inTick;

    void setClientPaused(boolean clientPaused) { this.clientPaused = clientPaused; }

    /** The client's render / simulation distance sliders (ServerLink.syncDistances); applied on the server thread after a tick. */
    private volatile int wantView, wantSim;

    void setClientDistances(int view, int sim) { wantView = Math.max(2, view); wantSim = Math.max(2, sim); }

    /** World generation's heavy fills run nearest these chunks first (WebBackgroundExecutor.setFocus): the players' chunks. */
    private void updateWorldgenFocus() {
        var players = getPlayerList().getPlayers();
        int[] focus = new int[players.size() * 2];
        for (int i = 0; i < players.size(); i++) {
            var c = players.get(i).chunkPosition();
            focus[2 * i] = c.x();
            focus[2 * i + 1] = c.z();
        }
        java.util.concurrent.WebBackgroundExecutor.setFocus(focus);
    }

    /** As the end of IntegratedServer.tickServer: follow the client's sliders. */
    private void applyClientDistances() {
        PlayerList players = getPlayerList();
        int view = wantView, sim = wantSim;
        if (view != players.getViewDistance()) {
            System.out.println("[worker] Changing view distance to " + view + ", from " + players.getViewDistance());
            players.setViewDistance(view);
        }
        if (sim != players.getSimulationDistance()) {
            System.out.println("[worker] Changing simulation distance to " + sim + ", from " + players.getSimulationDistance());
            players.setSimulationDistance(sim);
        }
    }

    @Override public boolean isPaused() { return paused; }

    /** As IntegratedServer.tickServer: pause while the client is paused or nobody is in the world, saving once on entering pause. */
    @Override
    protected void tickServer(BooleanSupplier haveTime) {
        boolean wasPaused = paused;
        paused = clientPaused || getPlayerList().getPlayers().isEmpty();
        if (!wasPaused && paused) {
            System.out.println("[worker] Saving and pausing game...");
            saveEverything(false, false, false);
        }
        if (paused) {
            tickConnection();
            for (ServerPlayer player : getPlayerList().getPlayers()) player.awardStat(Stats.TOTAL_WORLD_TIME);
            return;
        }
        if (wasPaused) {
            System.out.println("[worker] resuming");
            forceGameTimeSynchronization();
        }
        // The player is in: deferred background work (stronghold rings) may now use spare CPU.
        java.util.concurrent.WebBackgroundExecutor.release();
        long t0 = System.currentTimeMillis();
        inTick = true;
        try {
            super.tickServer(haveTime);
        } finally {
            inTick = false;
        }
        applyClientDistances();
        updateWorldgenFocus();
        reportTicks(t0, System.currentTimeMillis());
        // A server that is behind runs ticks back to back without parking, and fibers are cooperative: yield once per tick
        // so world generation (WebBackgroundExecutor.worldgen) gets a slice between ticks.
        try { Thread.sleep(1); } catch (InterruptedException e) { /* cooperative runtime */ }
    }

    private long statsStart;
    private int statsTicks;
    private long statsTickMillis;

    /**
     * Chunk delivery for the first player: chunks waiting to be sent, how many of those the chunk map can send now (FULL and
     * lit: {@code ChunkMap.getChunkToSend}), and how many of the view-distance square around the player are sendable. The
     * worker connection is a memory connection, so every sendable pending chunk goes out on the next tick (no batch limit):
     * a gap between "view" and the square's size is generation/lighting, not sending.
     */
    private String chunkSendStats() {
        var players = getPlayerList().getPlayers();
        if (players.isEmpty()) return "";
        ServerPlayer p = players.get(0);
        var level = p.level();
        var map = level.getChunkSource().chunkMap;
        var pending = web.shim.access.net_minecraft_server_network_PlayerChunkSender.field_get_pendingChunks(p.connection.chunkSender);
        int ready = 0;
        for (long pos : pending) if (map.getChunkToSend(pos) != null) ready++;
        int r = getPlayerList().getViewDistance(), cx = p.chunkPosition().x(), cz = p.chunkPosition().z(), view = 0;
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++)
                if (map.getChunkToSend(net.minecraft.world.level.ChunkPos.pack(cx + dx, cz + dz)) != null) view++;
        return ", send: pending " + pending.size() + " (ready " + ready + "), view " + view + "/" + (2 * r + 1) * (2 * r + 1) + " sendable (view " + r + ", sim " + getPlayerList().getSimulationDistance() + ")";
    }

    /** Every 10 s: ticks per second, mean tick time, chunks loaded in the overworld (to compare world generation strategies). */
    private void reportTicks(long t0, long t1) {
        if (statsStart == 0) statsStart = t0;
        statsTicks++;
        statsTickMillis += t1 - t0;
        long span = t1 - statsStart;
        if (span < 10_000) return;
        System.out.println("[tps] " + String.format("%.1f", statsTicks * 1000.0 / span) + " tps, tick " + (statsTickMillis / statsTicks)
            + " ms, loaded chunks " + overworld().getChunkSource().getLoadedChunksCount() + chunkSendStats());
        statsStart = t1;
        statsTicks = 0;
        statsTickMillis = 0;
    }

    @Override public LevelBasedPermissionSet operatorUserPermissions() { return LevelBasedPermissionSet.GAMEMASTER; }
    @Override public PermissionSet getFunctionCompilationPermissions() { return LevelBasedPermissionSet.GAMEMASTER; }
    @Override public boolean shouldRconBroadcast() { return true; }
    @Override public boolean shouldInformAdmins() { return true; }
    @Override protected SampleLogger getTickTimeLogger() { return tickTimeLogger; }
    @Override public boolean isTickTimeLoggingEnabled() { return false; }
    @Override public SystemReport fillServerSystemReport(SystemReport report) { report.setDetail("Type", "Web worker server"); return report; }
    @Override public boolean isDedicatedServer() { return false; }
    @Override public int getRateLimitPacketsPerSecond() { return 0; }
    @Override public int getCommandSpamThresholdSeconds() { return 0; }
    @Override public int getChatSpamThresholdSeconds() { return 0; }
    @Override public boolean useNativeTransport() { return false; }
    @Override public boolean isPublished() { return false; }
    @Override public int getMaxPlayers() { return 1; }

    @Override
    public boolean isSingleplayerOwner(NameAndId nameAndId) {
        return getSingleplayerProfile() != null && nameAndId.name().equalsIgnoreCase(getSingleplayerProfile().name());
    }

    @Override
    public LevelBasedPermissionSet getProfilePermissions(NameAndId nameAndId) {
        // As IntegratedServer: the owner is OWNER when opped; with cheats on everyone else gets ALL.
        if (isSingleplayerOwner(nameAndId)) {
            if (getPlayerList().isOp(nameAndId)) return LevelBasedPermissionSet.OWNER;
        } else if (worldData.isAllowCommands()) {
            return LevelBasedPermissionSet.ALL;
        }
        return super.getProfilePermissions(nameAndId);
    }
}
