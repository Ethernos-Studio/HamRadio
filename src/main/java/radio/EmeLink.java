package radio;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.MoonPhase;
import net.minecraft.world.phys.Vec3;
import radio.RadioCatalog.Mode;
import radio.RadioServer.Endpoint;
import radio.RadioServer.Session;
import radio.RadioServer.Site;
import radio.audio.ChannelRules;
import radio.audio.ComplexMixer;
import radio.propagation.LiveSpaceWeather;

/**
 * Earth-Moon-Earth (EME) moonbounce using the in-game sky Moon (Overworld only).
 *
 * <p>Moon direction matches MC 26.2 SkyRenderer exactly: MOON_ANGLE (degrees) drives
 * Ry(-90 deg) * Rx(theta) applied to local (0, 100, 0), yielding world unit vector
 * (-sin(theta), cos(theta), 0): rises in +x East, culminates at +y, sets in -x West.
 * Pointing an antenna at the Moon seen on screen therefore points at the reflector.
 */
public final class EmeLink {
    public static final double C_LIGHT = 299_792_458.0;
    private static final double MEAN_MOON_DISTANCE_M = 384_400_000.0;
    /** Apparent rotation rate matching one 24000-tick day (1200 s at 20 TPS). */
    public static final double GAME_MOON_OMEGA = Math.PI / 600.0;

    public record MoonState(double az, double el, double angleDeg, int phaseIndex, double illumination, double omegaRadS, Vec3 dir) {
        public static MoonState fromAngle(double angleDeg, int phaseIndex, double omegaRadS) {
            Vec3 dir = gameMoonDirection(angleDeg);
            double az = (Math.toDegrees(Math.atan2(dir.x, -dir.z)) % 360 + 360) % 360;
            double el = Math.toDegrees(Math.asin(Math.clamp(dir.y, -1, 1)));
            double illum = 0.5 * (1 + Math.cos(Math.PI * Math.floorMod(phaseIndex, 8) / 4.0));
            return new MoonState(az, el, angleDeg, Math.floorMod(phaseIndex, 8), illum, omegaRadS, dir);
        }
    }

    /** Exact unit world vector of the game sky Moon for a given MOON_ANGLE in degrees. */
    public static Vec3 gameMoonDirection(double angleDeg) {
        double rad = Math.toRadians(angleDeg);
        return new Vec3(-Math.sin(rad), Math.cos(rad), 0.0).normalize();
    }

    public static final String[] PHASE_NAMES = { "满月", "亏凸月", "下弦月", "残月", "新月", "娥眉月", "上弦月", "盈凸月" };

    private record CachedMoon(long tick, MoonState state) {}
    private static final Map<Level, CachedMoon> MOON_CACHE = new WeakHashMap<>();

    public static synchronized MoonState moonState(Level level, BlockPos pos) {
        if (level == null || !level.dimension().equals(Level.OVERWORLD) || !level.dimensionType().hasSkyLight()) return null;
        long tick = level.getGameTime();
        var hit = MOON_CACHE.get(level);
        if (hit != null && hit.tick() == tick) return hit.state();
        BlockPos at = pos != null ? pos : BlockPos.ZERO;
        double deg = level.environmentAttributes().getValue(EnvironmentAttributes.MOON_ANGLE, at).doubleValue();
        MoonPhase mp = level.environmentAttributes().getValue(EnvironmentAttributes.MOON_PHASE, at);
        var state = MoonState.fromAngle(deg, mp != null ? mp.index() : 0, GAME_MOON_OMEGA);
        if (MOON_CACHE.size() < 8) MOON_CACHE.put(level, new CachedMoon(tick, state));
        return state;
    }

    /** Pure observer velocity from celestial rotation at station (Omega = (0,0,-omega), x East, y Up, z South). */
    public static Vec3 observerVelocity(Vec3 relativeToOriginMetres, double omegaRadS, double effectiveRadiusKm) {
        double rEff = effectiveRadiusKm * 1000.0;
        double rx = relativeToOriginMetres.x * (rEff / 6_371_000.0);
        double ry = rEff + relativeToOriginMetres.y;
        // Local horizontal ring velocity with rising-Moon approach / setting-Moon recession geometry.
        return new Vec3(omegaRadS * ry, -omegaRadS * rx, 0.0);
    }

    /** Moon range rate in m/s (negative = approaching, positive = receding). */
    public static double rangeRateMps(double angleDeg, double omegaRadS, Vec3 relativeToOriginMetres, double effectiveRadiusKm) {
        Vec3 u = MoonState.fromAngle(angleDeg, 0, omegaRadS).dir();
        Vec3 vObs = observerVelocity(relativeToOriginMetres, omegaRadS, effectiveRadiusKm);
        return -u.dot(vObs);
    }

    /** Round-trip Doppler shift in Hz (positive = received frequency higher than transmitted). */
    public static double dopplerShiftHz(long hz, double rangeRateTxMps, double rangeRateRxMps) {
        return -(rangeRateTxMps + rangeRateRxMps) * hz / C_LIGHT;
    }

    public record PathResult(double signal, double snr, double noiseFloor, double spaceLoss, double atmoLoss,
                             double polarLoss, double speckleDb, double tSys, double moonNoiseK,
                             double shiftHz, double rawDopplerHz, double delaySeconds, double moonAz, double moonEl,
                             Vec3 moonDir, Vec3 bend) {
        public int delayTicks() { return Math.max(1, (int) Math.round(delaySeconds * 20.0)); }
    }

    private static boolean switchable(Site s) { return YagiDesign.isKind(s.ant()); }

    /** Polarization mismatch loss (dB) including Faraday rotation for linearly polarized antennas. */
    public static double polarizationLoss(Site src, Site dst, Vec3 ray, long clockTicks, double mhz, double kp, boolean faradayOn) {
        int pa = switchable(src) ? src.polarMode() : (src.vertical() ? 0 : 1);
        int pb = switchable(dst) ? dst.polarMode() : (dst.vertical() ? 0 : 1);
        boolean ca = pa >= 2, cb = pb >= 2;
        if (ca && cb) return pa == pb ? 0.35 : 21.0;
        if (ca || cb) return 3.01;
        Vec3 a = linearPolarization(src, pa, ray), b = linearPolarization(dst, pb, ray);
        if (a.lengthSqr() < 1e-6 || b.lengthSqr() < 1e-6) return 20;
        if (faradayOn) {
            double deg = faradayRotationDeg(clockTicks, src.pos(), dst.pos(), mhz, kp);
            b = rotateAround(b, ray, Math.toRadians(deg));
        }
        double cos = a.normalize().dot(b.normalize());
        return Math.min(25.0, -10 * Math.log10(Math.clamp(cos * cos, Math.pow(10, -2.5), 1)));
    }

    private static Vec3 linearPolarization(Site s, int mode, Vec3 ray) {
        if (YagiDesign.isKind(s.ant())) {
            var pose = s.fixedAim() != null ? s.fixedAim() : s.rotator() != null ? s.rotator().actual : null;
            Vec3 axis;
            if (pose != null) {
                var p = pose.transform(new AntennaGeometry.Point(mode == 1 ? 1 : 0, mode == 1 ? 0 : 1, 0));
                axis = new Vec3(p.x(), p.y(), p.z());
            } else axis = mode == 1 ? new Vec3(0, 1, 0).cross(ray) : new Vec3(0, 1, 0);
            Vec3 proj = axis.subtract(ray.scale(axis.dot(ray)));
            return proj.lengthSqr() < 1e-6 ? new Vec3(1, 0, 0) : proj.normalize();
        }
        return s.polarization(ray);
    }

    private static Vec3 rotateAround(Vec3 v, Vec3 axisUnit, double rad) {
        Vec3 k = axisUnit.normalize();
        return v.scale(Math.cos(rad)).add(k.cross(v).scale(Math.sin(rad))).add(k.scale(k.dot(v) * (1 - Math.cos(rad))));
    }

    /** Faraday rotation (degrees) scales with 1/f^2: strongest on 2 m, moderate on 1.25 m, weak on 70 cm. */
    public static double faradayRotationDeg(long clockTicks, Vec3 src, Vec3 dst, double mhz) {
        return faradayRotationDeg(clockTicks, src, dst, mhz, geomagneticKp(clockTicks));
    }
    public static double faradayRotationDeg(long clockTicks, Vec3 src, Vec3 dst, double mhz, double kp) {
        double amp = Math.min(175.0, 2_400_000.0 / Math.max(900.0, mhz * mhz));
        double tSec = clockTicks / 20.0;
        double phase = (src.x + dst.x) * 0.013 + (src.z - dst.z) * 0.017;
        double wave = 0.62 * Math.sin(tSec * 0.031 + phase) + 0.38 * Math.sin(tSec * 0.017 + 1.7 + phase * 0.3);
        return amp * wave * (1.0 + 0.1 * Math.max(0, kp - 3));
    }

    public static double moonNoiseKelvin(long hz, String kind, double moonIllum) {
        double hpbwRadAz = Math.toRadians(YagiDesign.isKind(kind) ? YagiDesign.azHpbwDeg(kind, hz) : 50.0);
        double hpbwRadEl = Math.toRadians(YagiDesign.isKind(kind) ? YagiDesign.elHpbwDeg(kind, hz) : 50.0);
        double fill = Math.min(1.0, 6.5e-5 / (1.53 * hpbwRadAz * hpbwRadEl));
        return fill * (135.0 + 95.0 * moonIllum);
    }

    /** Round-trip Earth-Moon-Earth propagation delay in seconds for a given 0..7 phase index. */
    public static double roundTripDelaySeconds(int phaseIndex) {
        return (2 * MEAN_MOON_DISTANCE_M / C_LIGHT) * (1.0 + 0.001 * Math.cos(Math.TAU * Math.floorMod(phaseIndex, 8) / 8.0));
    }

    /** Pure EME link-budget arithmetic shared by evaluate() and offline self-tests (pure JVM, no Minecraft world needed). */
    public static double[] linkBudgetCore(long hz, Mode mode, double watts, double txGain, double rxGain,
                                         double spaceLoss, double atmoLoss, double polarLoss, double speckleDb, double couplingDb,
                                         double txCoaxDb, double rxCoaxDb, double tAntK, int bwHz, double rawDopplerHz,
                                         boolean dopplerAuto, double interfereDbm) {
        double signal = RadioPhysics.wattsDbm(watts) + txGain + rxGain - spaceLoss - atmoLoss - txCoaxDb - rxCoaxDb - polarLoss - speckleDb - couplingDb;
        double shift = dopplerAuto ? rawDopplerHz * 0.02 : rawDopplerHz;
        double spreadPenalty = dopplerAuto ? 0.0 : Math.min(6.0, Math.abs(rawDopplerHz) * 0.012);
        double noiseFloor = noiseFloorDbm(hz, bwHz, tAntK, rxCoaxDb);
        double noise = Double.isFinite(interfereDbm) ? RadioPhysics.addDbm(noiseFloor, interfereDbm) : noiseFloor;
        double snr = signal - noise - spreadPenalty;
        double att = Math.pow(10, -rxCoaxDb / 10.0);
        double tSys = tAntK * att + 290.0 * (1 - att) + 290.0 * (Math.pow(10, 0.04) - 1);
        return new double[]{signal, noiseFloor, snr, tSys, shift, rawDopplerHz, spreadPenalty};
    }

    /** Cold-sky antenna noise temperature (K): CMB + atmosphere + galactic background + ground sidelobes + Moon. */
    public static double antennaNoiseKelvin(long hz, double moonElDeg, int polarMode, String kind, double moonIllum) {
        double mhz = hz / 1e6;
        double tSky = 2.7 + 4.0 + 38.0 * Math.pow(144.0 / Math.max(20.0, mhz), 2.3);
        double sinEl = Math.sin(Math.toRadians(Math.clamp(moonElDeg, 0, 90)));
        double groundFrac = Math.clamp(0.05 + 0.14 * (1 - sinEl) - 0.02 * Math.log10(Math.max(1.0, YagiDesign.isKind(kind) ? YagiDesign.boomWavelengths(kind, hz) : 1)), 0.04, 0.24);
        return tSky * (1 - groundFrac) + 290.0 * groundFrac + moonNoiseKelvin(hz, kind, moonIllum);
    }

    /** System noise floor at RX input jack (after passive coax loss) including masthead preamp (0.4 dB NF). */
    public static double noiseFloorDbm(long hz, int bwHz, double tAntKelvin, double coaxLossDb) {
        double atten = Math.pow(10, -coaxLossDb / 10.0);
        double tReceiver = 290.0 * (Math.pow(10, 0.4 / 10.0) - 1.0);
        double tSys = tAntKelvin * atten + 290.0 * (1.0 - atten) + tReceiver;
        return -173.98 + 10 * Math.log10(Math.max(1, bwHz)) + 10 * Math.log10(Math.max(10, tSys) / 290.0);
    }

    /** Local terrain / building obstruction toward the Moon along line of sight. */
    public static double moonObstructionLoss(ServerLevel level, Vec3 from, Vec3 moonDir) {
        double loss = 0;
        for (int i = 1; i <= 80; i++) {
            double d = i * 2.0;
            BlockPos p = BlockPos.containing(from.x + moonDir.x * d, from.y + moonDir.y * d, from.z + moonDir.z * d);
            if (!level.hasChunkAt(p)) { loss += 0.15; continue; }
            if (level.getBlockState(p).canOcclude()) loss += 4.5;
            if (loss > 60) return loss;
        }
        return Math.min(60, loss);
    }

    private static final Map<String, Double> OBSTRUCT_CACHE = new HashMap<>();
    private static long obstructCacheTick = -1;
    private static double cachedObstruction(ServerLevel level, Site site, Vec3 moonDir, long now) {
        if (now != obstructCacheTick) { OBSTRUCT_CACHE.clear(); obstructCacheTick = now; }
        String key = site.pos().x + "," + site.pos().y + "," + site.pos().z + ":" + Math.round(moonDir.x * 50) + ":" + Math.round(moonDir.z * 50);
        var cached = OBSTRUCT_CACHE.get(key);
        if (cached != null) return cached;
        double v = moonObstructionLoss(level, site.pos(), moonDir);
        OBSTRUCT_CACHE.put(key, v);
        return v;
    }

    private static double geomagneticKp(long clockTicks) {
        var feed = LiveSpaceWeather.feed();
        if (feed != null && feed.live(System.currentTimeMillis() / 1000)) return feed.kp();
        return 2.5 + 1.5 * Math.sin(clockTicks * Math.TAU / (8 * 24000.0));
    }

    /** Full EME link budget TX Site -> Moon -> RX Site. Returns null when EME disabled, off-Overworld or Moon too low. */
    public static PathResult evaluate(ServerLevel level, Site src, Site dst, long hz, Mode mode, double watts,
                                      Tuning rxTuning, double interfereDbm) {
        if (!RadioServer.emeEnabled || level == null || src == null || dst == null) return null;
        var moon = moonState(level, BlockPos.containing(src.pos()));
        var moonDst = moonState(level, BlockPos.containing(dst.pos()));
        if (moon == null || moonDst == null) return null;
        double minEl = RadioServer.emeMinMoonEl;
        if (moon.el() < minEl || moonDst.el() < minEl) return null;

        long now = level.getGameTime();
        double obA = cachedObstruction(level, src, moon.dir(), now), obB = cachedObstruction(level, dst, moonDst.dir(), now);
        double mhz = hz / 1e6;
        double spaceLoss = 251.0 + 20 * Math.log10(Math.max(1, mhz) / 144.0) + 0.8 * Math.cos(Math.TAU * moon.phaseIndex() / 8.0);
        double elMin = Math.min(moon.el(), moonDst.el());
        double atmoLoss = Math.min(3.0, 0.18 / Math.max(0.04, Math.sin(Math.toRadians(elMin)))) + obA + obB;

        double txGain = src.gain(moon.dir()), rxGain = dst.gain(moonDst.dir());
        double polar = polarizationLoss(src, dst, moon.dir(), now, mhz, geomagneticKp(now), true);

        double ts = now / 20.0, seed = (src.pos().x + dst.pos().x) * 0.07 + src.pos().z * 0.03;
        double speckle = 1.2 * Math.sin(ts * 3.7 + seed) + 0.8 * Math.sin(ts * 7.3 + seed * 1.7);

        double txCoax = RadioPhysics.coax(mhz, src.coax()), rxCoax = RadioPhysics.coax(mhz, dst.coax());
        double coupling = src.coupling() + dst.coupling();
        double rateA = rangeRateMps(moon.angleDeg(), moon.omegaRadS(), src.pos(), RadioServer.emeDopplerRadiusKm);
        double rateB = rangeRateMps(moonDst.angleDeg(), moonDst.omegaRadS(), dst.pos(), RadioServer.emeDopplerRadiusKm);
        double rawShift = dopplerShiftHz(hz, rateA, rateB);
        boolean auto = rxTuning != null ? rxTuning.emeDopplerAuto : RadioServer.emeDopplerAutoDefault;
        double tAnt = antennaNoiseKelvin(hz, moonDst.el(), dst.polarMode(), dst.ant(), moonDst.illumination());
        int bw = rxTuning != null ? rxTuning.bandwidthFor(mode) : mode.bandwidth();
        double[] core = linkBudgetCore(hz, mode, watts, txGain, rxGain, spaceLoss, atmoLoss, polar, speckle, coupling, txCoax, rxCoax, tAnt, bw, rawShift, auto, interfereDbm);
        double signal = core[0], noiseFloor = core[1], snr = core[2], tSys = core[3], shift = core[4];
        double delaySec = roundTripDelaySeconds(moon.phaseIndex());
        Vec3 bend = src.pos().lerp(dst.pos(), 0.5).add(moon.dir().scale(128));
        return new PathResult(signal, snr, noiseFloor, spaceLoss, atmoLoss, polar, speckle, tSys,
            moonNoiseKelvin(hz, dst.ant(), moonDst.illumination()), shift, rawShift, delaySec, moon.az(), moon.el(), moon.dir(), bend);
    }

    public static void clear() {
        AUDIO_QUEUE.clear(); FT8_QUEUE.clear(); OBSTRUCT_CACHE.clear(); MOON_CACHE.clear();
        EME_AUDIO_SLOT.clear(); SELF_FT8_SEEN.clear();
    }

    // ---------- Server delayed delivery queues (server thread only) ----------

    private record PendingAudio(long due, ServerLevel level, UUID senderId, UUID receiverId, byte[] data, Mode mode,
                                long txHz, long watchHz, Site src, double watts, boolean selfEcho, int oscTx, int oscRx,
                                double interfereDbm) {}
    private record PendingFt8(long due, long slotId, ServerLevel level, UUID senderId, UUID receiverId, String text, String senderName,
                              long txHz, long watchHz, Site src, double watts) {}

    private static final List<PendingAudio> AUDIO_QUEUE = new ArrayList<>();
    private static final List<PendingFt8> FT8_QUEUE = new ArrayList<>();
    private static final Map<UUID, Long> EME_AUDIO_SLOT = new HashMap<>();
    private static final Map<UUID, Map<String, Long>> SELF_FT8_SEEN = new HashMap<>();
    private static final int MAX_PENDING = 6000;

    /** Per-receiver wall-clock-aligned slot sequencer so delayed frames are never dropped by the playback queue. */
    static long nextEchoSlot(UUID receiverId, long nowReal) {
        long wall = Math.floorDiv(nowReal, 20_000_000L);
        long prev = EME_AUDIO_SLOT.getOrDefault(receiverId, Long.MIN_VALUE);
        long next = Math.min(wall + 4, Math.max(wall - 2, prev + 1));
        EME_AUDIO_SLOT.put(receiverId, next);
        return next;
    }

    static int scheduleVoiceFor(UUID receiverId, ServerPlayer sender, Site src, Site dst, Tuning.Watch watch, byte[] data,
                                long txHz, Mode mode, double watts, Tuning rxTune, double interfereDbm) {
        if (dst == null || watch == null || data == null) return 0;
        PathResult r = evaluate(sender.level(), src, dst, txHz, mode, watts, rxTune, interfereDbm);
        if (r == null || r.snr() < mode.requiredSnr()) return 0;
        if (Math.abs(r.shiftHz()) > ComplexMixer.MAX_OFFSET - 80) return 0;
        int delayTicks = r.delayTicks();
        if (delayTicks > 120) return 0;
        if (AUDIO_QUEUE.size() >= MAX_PENDING) AUDIO_QUEUE.remove(0);
        AUDIO_QUEUE.add(new PendingAudio(sender.level().getGameTime() + delayTicks, sender.level(), sender.getUUID(), receiverId,
            data, mode, txHz, watch.hz(), src, watts, sender.getUUID().equals(receiverId),
            sender.getUUID().hashCode(), receiverId.hashCode(), interfereDbm));
        Vec3 up = src.pos().add(r.moonDir().scale(110));
        WaveView.tracePath(sender.level(), src.pos(), up, "eme", List.of(), txHz, 0, Long.MAX_VALUE);
        return 1;
    }

    static void scheduleFt8For(UUID receiverId, ServerPlayer sender, Site src, long txHz, long watchHz, String text,
                               Tuning rxTune, double watts, double terrestrialSnr) {
        Site dstSite = srcForProbe(receiverId, sender, watchHz);
        if (dstSite == null) return;
        PathResult r = evaluate(sender.level(), src, dstSite, txHz, Mode.FT8, watts, rxTune, Double.NaN);
        if (r == null || Math.abs(r.shiftHz()) > 90) return;
        if (terrestrialSnr > -50.0 && r.snr() <= terrestrialSnr + 1.0) return;
        if (r.snr() < Mode.FT8.requiredSnr() - 14.0) return;
        if (FT8_QUEUE.size() >= 512) FT8_QUEUE.remove(0);
        String[] parts = text.split(" ");
        String stx = parts.length > 1 ? parts[1] : text;
        FT8_QUEUE.add(new PendingFt8(sender.level().getGameTime() + r.delayTicks(), sender.level().getGameTime() / 300,
            sender.level(), sender.getUUID(), receiverId, text, stx, txHz, watchHz, src, watts));
    }

    private static Site srcForProbe(UUID receiverId, ServerPlayer sender, long watchHz) {
        var p = sender.level().getServer().getPlayerList().getPlayer(receiverId);
        if (p == null || p.level() != sender.level()) return null;
        var s = RadioServer.sessions.get(receiverId);
        var ep = s != null ? RadioServer.endpoint(p, s) : null;
        return ep != null ? ep.site(watchHz) : null;
    }

    private static boolean ft8Tuned(Tuning t, long txHz, long watchHz) {
        return Math.abs(t.hz - txHz) <= 3000 || Math.abs(t.currentHz() - txHz) <= 3000 || Math.abs(t.currentHz() - watchHz) <= 3000
            || (t.hasB() && Math.abs(t.second - txHz) <= 3000);
    }

    public static void tick(MinecraftServer server) {
        long nowReal = System.nanoTime();
        for (var it = AUDIO_QUEUE.iterator(); it.hasNext(); ) {
            var q = it.next();
            if (q.level().getGameTime() < q.due()) continue;
            it.remove();
            if (q.level().getGameTime() > q.due() + 240) continue;
            ServerPlayer rp = server.getPlayerList().getPlayer(q.receiverId());
            if (rp == null || rp.level() != q.level()) continue;
            var sess = RadioServer.sessions.get(q.receiverId());
            if (sess == null) continue;
            Endpoint rx = RadioServer.endpoint(rp, sess);
            if (rx == null || !rx.hasPower(1) || rx.level() != q.level()) continue;
            if (!q.selfEcho() && RadioServer.onAir(rx)) continue; // half-duplex for others; self-echo audible on return
            Tuning.Watch watch = null;
            for (var w : rx.t().watches()) if (w.hz() == q.watchHz() && w.mode() == q.mode()) { watch = w; break; }
            if (watch == null || (!watch.mode().voice() && watch.mode() != Mode.CW)) continue;
            Site dstSite = rx.site(watch.hz());
            if (dstSite == null) continue;
            PathResult r = evaluate(q.level(), q.src(), dstSite, q.txHz(), q.mode(), q.watts(), rx.t(), q.interfereDbm());
            if (r == null || r.snr() < watch.mode().requiredSnr()) continue;
            long emeCarrier = Math.round(q.txHz() + r.shiftHz());
            long delta = emeCarrier - watch.hz();
            boolean admitted = watch.mode() == Mode.CW
                ? ChannelRules.cwPass(delta, rx.t().cwPitch, rx.t().bandwidthFor(Mode.CW))
                : ChannelRules.pass(delta, rx.t().bandwidthFor(watch.mode()));
            if (!admitted) continue;

            boolean extended = ServerPlayNetworking.canSend(rp, Packets.ChannelFrame.TYPE);
            double snr = r.snr(), signal = r.signal();
            // EME uses the cold-sky noise floor rather than terrestrial -124 dBm squelch reference.
            if (!ChannelRules.open(watch.squelch(), snr, signal, watch.mode().requiredSnr(), r.noiseFloor())) continue;
            if (watch.squelch() == 0 && snr < watch.mode().requiredSnr()) continue;

            Session sq = rx.session();
            long nowG = q.level().getGameTime();
            boolean first = nowG - sq.heardAt > 20;
            sq.signal = signal; sq.snr = snr;
            sq.budget = String.format(Locale.ROOT, "月面反射  路径损耗 %.1f dB  馈线 %.1f dB  极化 %.1f dB  SNR %.1f dB%s",
                r.spaceLoss() + r.atmoLoss(), RadioPhysics.coax(q.txHz() / 1e6, q.src().coax()) + RadioPhysics.coax(q.txHz() / 1e6, dstSite.coax()),
                r.polarLoss(), snr, q.selfEcho() ? "  [自听回波]" : "");
            sq.heardAt = nowG; sq.heardHz = watch.hz(); sq.heardMode = watch.mode();
            if (first) sq.log((q.selfEcho() ? "EME 回波：自己的月面回声 " : "EME RX 月面信号 ") + String.format(Locale.ROOT, "%.1f dBm", signal));
            if (extended) {
                long source = q.selfEcho() ? 0x454D455F73656C66L : (q.senderId().getMostSignificantBits() ^ q.senderId().getLeastSignificantBits());
                double off = ChannelRules.offset(emeCarrier, watch.hz(), q.oscTx(), q.oscRx(), 0);
                if (ComplexMixer.allowed(off)) {
                    long slot = nextEchoSlot(q.receiverId(), nowReal);
                    ServerPlayNetworking.send(rp, new Packets.ChannelFrame(q.data(), watch.mode().ordinal(), source, slot, ChannelRules.gain(signal), (float) off, false));
                    sq.rxTailUntil = nowG + 4;
                    sq.overload = 0; sq.overloadAt = nowG;
                }
            } else if (ServerPlayNetworking.canSend(rp, Packets.Audio.TYPE)) {
                ServerPlayNetworking.send(rp, new Packets.Audio(q.data(), watch.mode().ordinal(), (float) Math.clamp((snr - 2) / 25, 0, 1)));
            }
            WaveView.tracePath(q.level(), q.src().pos(), dstSite.pos(), "eme",
                List.of(q.src().pos().add(r.moonDir().scale(110)), dstSite.pos().add(r.moonDir().scale(110))), q.txHz(), 0, Long.MAX_VALUE);
            RadioServer.qsoNoteEme(rp, q.senderId(), watch.hz(), watch.mode(), signal, snr, q.selfEcho(), dstSite.pos(), q.src().pos());
        }

        for (var it = FT8_QUEUE.iterator(); it.hasNext(); ) {
            var q = it.next();
            if (q.level().getGameTime() < q.due()) continue;
            it.remove();
            ServerPlayer rp = server.getPlayerList().getPlayer(q.receiverId());
            if (rp == null || rp.level() != q.level()) continue;
            var sess = RadioServer.sessions.get(q.receiverId());
            if (sess == null) continue;
            Endpoint rx = RadioServer.endpoint(rp, sess);
            if (rx == null) continue;
            boolean selfEcho = q.senderId().equals(q.receiverId());
            if (!selfEcho && RadioServer.onAir(rx)) continue;
            if (rx.t().currentMode() != Mode.FT8 && rx.t().mode != Mode.FT8) continue;
            if (!ft8Tuned(rx.t(), q.txHz(), q.watchHz())) continue;
            Site dstSite = rx.site(q.watchHz());
            if (dstSite == null) continue;
            PathResult r = evaluate(q.level(), q.src(), dstSite, q.txHz(), Mode.FT8, q.watts(), rx.t(), Double.NaN);
            if (r == null || Math.abs(r.shiftHz()) > 90) continue;
            double pDecode = TxQuality.ft8DecodeProbability(r.snr(), Mode.FT8.requiredSnr());
            if (pDecode < 0.02) continue;
            if (TxQuality.ft8Decodes(r.snr(), Mode.FT8.requiredSnr(), q.slotId(), q.senderName(), q.receiverId().getLeastSignificantBits())) {
                long nowG = q.level().getGameTime();
                int db = Math.clamp(TxQuality.ft8ReportDb(r.snr()), -50, 49);
                var msg = new RadioServer.Ft8Rx(q.slotId(), q.txHz(), db, q.senderName(), q.text(), TxQuality.ft8AudioOffset(q.senderName()));
                if (selfEcho) {
                    var seen = SELF_FT8_SEEN.computeIfAbsent(q.receiverId(), k -> new HashMap<>());
                    String key = q.senderName() + "|" + q.text();
                    Long prev = seen.get(key);
                    if (prev != null && nowG - prev < 260) continue;
                    seen.put(key, nowG);
                    if (rx.session().ft8.size() >= 24) rx.session().ft8.removeFirst();
                    rx.session().ft8.addLast(msg);
                    rx.session().signal = r.signal(); rx.session().snr = r.snr(); rx.session().heardAt = nowG;
                    rx.session().heardHz = q.watchHz(); rx.session().heardMode = Mode.FT8;
                    sqNoteFt8(rx.session(), q.text(), r);
                    RadioServer.qsoNoteEmeFt8Self(rp, msg, q.watchHz(), r.signal(), r.snr(), dstSite.pos());
                } else if (rx.session().receiveFt8(msg, nowG)) {
                    sqNoteFt8(rx.session(), q.text(), r);
                    RadioServer.qsoNoteEme(rp, q.senderId(), q.watchHz(), Mode.FT8, r.signal(), r.snr(), false, dstSite.pos(), q.src().pos());
                    RadioServer.qsoNoteFt8(rp, server.getPlayerList().getPlayer(q.senderId()), msg, q.txHz(), true);
                    RadioServer.maybeAutoReply(rx, msg, nowG);
                }
            }
        }
    }

    private static void sqNoteFt8(RadioServer.Session s, String text, PathResult r) {
        s.log(String.format(Locale.ROOT, "EME 月面反射 FT8（SNR %.1f dB）：%s", r.snr(), text));
        s.ft8State = "月面反射解出（SNR " + String.format(Locale.ROOT, "%.1f", r.snr()) + " dB）";
    }
}
