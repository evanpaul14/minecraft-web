package web.shim;

import net.minecraft.server.players.PlayerList;

/**
 * Caps the view / simulation distance at vanilla's default of 12. The integrated server runs on one JS thread, so 12 chunks (~600 to
 * generate, light and send) loads slowly; lower both here and in WorkerServer if it never finishes. Calls inside shim classes are not
 * redirected, so these reach the originals.
 */
public final class net_minecraft_server_players_PlayerList {
    private net_minecraft_server_players_PlayerList() {}
    static final int MAX_VIEW = 12, MAX_SIM = 12;

    public static void override_setViewDistance(PlayerList self, int distance) { self.setViewDistance(Math.min(distance, MAX_VIEW)); }
    public static void override_setSimulationDistance(PlayerList self, int distance) { self.setSimulationDistance(Math.min(distance, MAX_SIM)); }
}
