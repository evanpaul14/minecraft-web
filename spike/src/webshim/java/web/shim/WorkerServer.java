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
    static final int VIEW_DISTANCE = 4, SIMULATION_DISTANCE = 4;

    private final LocalSampleLogger tickTimeLogger = new LocalSampleLogger(TpsDebugDimensions.values().length);

    public WorkerServer(Thread thread, LevelStorageSource.LevelStorageAccess access, PackRepository packRepository, WorldStem worldStem,
                        Services services, LevelLoadListener loadListener, GameProfile owner) {
        super(thread, access, packRepository, worldStem, Optional.empty(), Proxy.NO_PROXY, DataFixers.getDataFixer(), services, loadListener,
            false, new NotificationManager());
        setSingleplayerProfile(owner);
        PlayerList players = new PlayerList(this, registries(), playerDataStorage, notificationManager()) {};
        players.setViewDistance(VIEW_DISTANCE);
        players.setSimulationDistance(SIMULATION_DISTANCE);
        setPlayerList(players);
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

    /** Set from the page (pause screen open); see ServerLink.syncPause. */
    private volatile boolean clientPaused;
    private boolean paused;

    void setClientPaused(boolean clientPaused) { this.clientPaused = clientPaused; }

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
        super.tickServer(haveTime);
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
