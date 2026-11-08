package web.shim;

import net.minecraft.client.multiplayer.LevelLoadTracker;

/** Diagnostic: report the client's level-load state machine (WaitingForServer -> WaitingForPlayerChunk -> ready). */
public final class net_minecraft_client_multiplayer_LevelLoadTracker {
    private net_minecraft_client_multiplayer_LevelLoadTracker() {}
    private static int ticks;

    public static void override_loadingPacketsReceived(LevelLoadTracker self) {
        System.out.println("[load] loadingPacketsReceived (server sent LEVEL_CHUNKS_LOAD_START)");
        self.loadingPacketsReceived();
    }

    public static void override_tickClientLoad(LevelLoadTracker self) {
        self.tickClientLoad();
        if (++ticks % 100 == 0)
            System.out.println("[load] tick " + ticks + " waitingForPlayerChunk=" + (self.getPlayerCompiledSectionCallback() != null) + " ready=" + self.isLevelReady());
    }
}
