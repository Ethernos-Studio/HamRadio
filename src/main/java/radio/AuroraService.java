package radio;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.Map;

/** Space-weather driven aurora events: a real Kp>=5 online feed or a deterministic fallback window
 *  offline. While active, {@link RadioSky#aurora} opens VHF aurora-scatter paths and the client
 *  renders northern-sky particles; the space weather screen and field meter surface the status. */
final class AuroraService {
    private static volatile boolean active;
    private static volatile boolean testForced, testOverride;
    private AuroraService() {}
    static boolean active() { return testForced ? testOverride : active; }
    /** Test hook: force the aurora flag regardless of the space-weather feed. */
    static boolean forTest(boolean force) { testForced = true; testOverride = force; return force; }

    static boolean compute(MinecraftServer server) {
        var f = radio.propagation.LiveSpaceWeather.feed();
        if (f.kp() >= 5) return true;
        long gt = server.overworld().getGameTime();
        long day = gt / 24000L, tod = gt % 24000L;
        boolean night = tod >= 13000 && tod < 23000;
        return night && day % 3 == 1;
    }

    static void tick(MinecraftServer server) {
        if (testForced) { active = testOverride; return; }
        boolean now = compute(server);
        if (now != active || (now && server.getTickCount() % 600 == 0)) {
            active = now;
            for (ServerPlayer p : server.getPlayerList().getPlayers())
                if (ServerPlayNetworking.canSend(p, Packets.State.TYPE))
                    ServerPlayNetworking.send(p, new Packets.State("aurora", RadioServer.JSON.toJson(Map.of("active", now))));
        }
    }
}
