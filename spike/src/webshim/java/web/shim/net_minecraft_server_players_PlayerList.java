package web.shim;

import net.minecraft.server.players.PlayerList;

/**
 * The integrated server runs on one JS thread, so a default 12-chunk view / simulation distance (~600 chunks to generate, light and send)
 * never finishes loading. Clamp both to a small radius. Calls inside shim classes are not redirected, so these reach the originals.
 */
public final class net_minecraft_server_players_PlayerList {
    private net_minecraft_server_players_PlayerList() {}
    static final int MAX_VIEW = 4, MAX_SIM = 4;

    public static void override_setViewDistance(PlayerList self, int distance) { self.setViewDistance(Math.min(distance, MAX_VIEW)); }
    public static void override_setSimulationDistance(PlayerList self, int distance) { self.setSimulationDistance(Math.min(distance, MAX_SIM)); }
}
