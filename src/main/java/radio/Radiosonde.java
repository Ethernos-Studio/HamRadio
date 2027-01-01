package radio;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;


import java.util.*;

/** Virtual radiosonde balloon: launches from a player, climbs with a slow wind drift, broadcasts
 *  APRS-style telemetry to nearby receivers through their radio panel log, then lands and drops
 *  itself (plus paper) for recovery. Pure server-side state — the client needs nothing new. */
public final class Radiosonde {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    public static final int FLIGHT_TICKS = 12000;      // 10 real minutes
    public static final int ASCENT_TICKS = 2400;
    public static final int DESCENT_START = 9600;
    static final double DRIFT_PER_TICK = 0.14;  // ~1700 blocks per flight
    public static final int TELEMETRY_INTERVAL = 200;  // 10 s
    static final double DECODE_RANGE = 3000;    // blocks

    public record Sounder(UUID id, String call, String dim, long startTick, double x0, double y0, double z0, boolean landed) {}

    static final Map<UUID, Sounder> ACTIVE = new HashMap<>();
    private static int counter;

    private Radiosonde() {}

    static String launch(ServerPlayer p) {
        if (ACTIVE.size() >= 12) return "同时飞行的探空气球已达上限（12）";
        UUID id = UUID.randomUUID();
        String call = "SONDE-" + (counter++ % 9 + 1);
        var pos = p.position();
        ACTIVE.put(id, new Sounder(id, call, p.level().dimension().identifier().toString(),
                p.level().getGameTime(), pos.x, pos.y, pos.z, false));
        if (p.level().getServer() != null) broadcast(p.level().getServer());
        return "探空气球已放飞（" + call + "）：爬升漂移约 10 分钟，403.5 MHz 遥测，落地后可回收";
    }

    /** Broadcasts active balloons of each player's dimension (within render range) for the client billboard. */
    public static void broadcast(MinecraftServer server) {
        try {
            broadcastInner(server);
        } catch (RuntimeException e) {
            LOGGER.warn("radiosonde broadcast error", e);
        }
    }

    private static void broadcastInner(MinecraftServer server) {
        var byDim = new java.util.HashMap<String, java.util.List<Map<String, Object>>>();
        for (var s : ACTIVE.values()) {
            double t = server.overworld().getGameTime() - s.startTick();
            if (t < 0 || t >= FLIGHT_TICKS) continue;
            var pos = sounderPosFor(s, t);
            byDim.computeIfAbsent(s.dim(), k -> new ArrayList<>()).add(Map.of(
                    "x0", s.x0(), "y0", s.y0(), "z0", s.z0(), "start", s.startTick(),
                    "call", s.call(), "x", (double) pos.getX(), "y", (double) pos.getY(), "z", (double) pos.getZ()));
        }
        for (var p : server.getPlayerList().getPlayers()) {
            if (!ServerPlayNetworking.canSend(p, Packets.State.TYPE)) continue;
            var dim = p.level().dimension().identifier().toString();
            var list = byDim.getOrDefault(dim, List.of());
            ServerPlayNetworking.send(p, new Packets.State("sonde", RadioServer.JSON.toJson(
                    Map.of("dim", dim, "list", list))));
        }
    }

    public static double altitude(double t) {
        if (t < ASCENT_TICKS) return 256.0 * (0.5 - 0.5 * Math.cos(Math.PI * t / ASCENT_TICKS));
        if (t < DESCENT_START) return 256.0;
        double k = (t - DESCENT_START) / (double) (FLIGHT_TICKS - DESCENT_START);
        return 256.0 * (1 - k * k);
    }

    static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
        try {
            tickInner(server);
        } catch (RuntimeException e) {
            LOGGER.warn("radiosonde tick error", e);
        }
    }

    private static void tickInner(MinecraftServer server) {
        long now = server.overworld().getGameTime();
        for (var it = ACTIVE.values().iterator(); it.hasNext();) {
            var s = it.next();
            ServerLevel level = null;
            for (ServerLevel l : server.getAllLevels())
                if (l.dimension().identifier().toString().equals(s.dim())) { level = l; break; }
            if (level == null) continue;
            double t = now - s.startTick();
            if (t >= FLIGHT_TICKS) {
                var landing = landingPos(s, t);
                if (level.isLoaded(landing)) {
                    int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, landing.getX(), landing.getZ());
                    level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level,
                            landing.getX() + .5, top + 1, landing.getZ() + .5, new ItemStack(HamRadio.ITEMS.get("radiosonde"))));
                    level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level,
                            landing.getX() + .9, top + 1, landing.getZ() + .5, new ItemStack(net.minecraft.world.item.Items.PAPER, 2)));
                    it.remove();
                }
                continue;
            }
            if (((int) t) % TELEMETRY_INTERVAL == 0) {
                var pos = sounderPosFor(s, t);
                double alt = altitude(t);
                double temp = 18 - alt * 0.055;
                // BlockPos.getX/Y/Z 返回 int：必须先转 double，否则 %.0f 抛 IllegalFormatConversionException
                String text = String.format(java.util.Locale.ROOT,
                        "%s 位置 X %.0f Y %.0f Z %.0f · 高度 %.0f m · 温度 %.1f °C · 气压 %.0f hPa",
                        s.call(), (double) pos.getX() + .5, pos.getY() + alt, (double) pos.getZ() + .5, alt, temp, 1013 - alt * 0.12);
                deliver(level, s, pos, text);
            }
        }
    }

    public static BlockPos sounderPosFor(Sounder s, double t) {
        double dx = Math.sin(s.startTick() * .0007 + t * .00021) * DRIFT_PER_TICK * t;
        double dz = Math.cos(s.startTick() * .0006 + t * .00017) * DRIFT_PER_TICK * t;
        double y = s.y0() + altitude(t);
        return BlockPos.containing(s.x0() + dx, y, s.z0() + dz);
    }

    private static BlockPos landingPos(Sounder s, double t) {
        var p = sounderPosFor(s, t);
        return new BlockPos(p.getX(), 0, p.getZ());
    }

    /** Delivers a telemetry line to players with a powered APRS radio within decode range. */
    private static void deliver(ServerLevel level, Sounder s, BlockPos pos, String text) {
        for (var p : level.players()) {
            if (p.position().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(pos)) > DECODE_RANGE) continue;
            var e = RadioServer.endpoint(p, RadioServer.sessions.get(p.getUUID()));
            if (e == null || !e.hasPower(1)) continue;
            boolean aprs = e.t().mode == RadioCatalog.Mode.APRS || e.t().aprsWatch() != null;
            if (!aprs) continue;
            var site = e.site(434_500_000L, true);
            if (site == null) continue; // 天线不兼容 70 cm
            e.session().log("APRS " + text);
        }
    }
}
