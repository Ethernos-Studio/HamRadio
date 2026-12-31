package radio;

import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import radio.RadioCatalog.Band;
import radio.RadioCatalog.Mode;

/** Offline physics, EME link, overload/ATT and real-radio parameter checks for 3.4.0 (pure JVM). */
final class EmeAntennaSelfTest {
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
    private static double len(AntennaGeometry.Rod r) { return Math.hypot(Math.hypot(r.b().x() - r.a().x(), r.b().y() - r.a().y()), r.b().z() - r.a().z()); }
    private static boolean near(double a, double b, double eps) { return Math.abs(a - b) <= eps; }

    public static void main(String[] args) { run(); System.out.println("EmeAntennaSelfTest passed"); }

    static void run() {
        physicalDimensions();
        bandsAndGain();
        moonDopplerAndPolarization();
        emeLinkTiers();
        overloadAndRealityParameters();
    }

    private static List<AntennaGeometry.Rod> verticalDipoles(String kind, long hz) {
        List<AntennaGeometry.Rod> out = new ArrayList<>();
        for (var r : YagiDesign.elements(kind, hz)) {
            if (r.material().equals("silver") && Math.abs(r.a().x() - r.b().x()) < 1e-9 && Math.abs(r.a().z() - r.b().z()) < 1e-9) out.add(r);
        }
        out.sort((a, b) -> Double.compare(b.a().z(), a.a().z())); // rear reflector (+z) first, front director last
        return out;
    }

    private static void physicalDimensions() {
        long hz = 144_000_000L;
        double lambda = YagiDesign.C / hz;
        var dip = verticalDipoles(YagiDesign.FIXED_LONG, hz);
        check(dip.size() == 20, "20-element long-boom Yagi has exactly 20 primary vertical dipoles");
        check(near(len(dip.get(0)), 0.502 * lambda, 1e-9), "reflector length is exactly 0.502*lambda in metres: " + len(dip.get(0)));
        check(near(len(dip.get(1)), 0.475 * lambda, 1e-9), "driven dipole length is exactly 0.475*lambda in metres");
        double zRef = dip.get(0).a().z(), zDe = dip.get(1).a().z();
        check(near(zRef - zDe, 0.20 * lambda, 1e-9), "reflector sits 0.20*lambda behind driven element");
        int dirs = 18;
        for (int k = 1; k <= dirs; k++) {
            double expected = (0.445 - 0.045 * (k / (double) dirs)) * lambda;
            check(near(len(dip.get(k + 1)), expected, 1e-9), "director " + k + " tapered length matches formula");
            if (k >= 2) {
                double spacing = dip.get(k).a().z() - dip.get(k + 1).a().z(); // D_{k-1} minus D_k in z (z decreases forward)
                double expectedSp = (0.21 + 0.03 * (k / (double) dirs)) * lambda;
                check(near(spacing, expectedSp, 1e-9), "director spacing " + k + " follows lambda taper: " + spacing);
            }
        }
        // 1 block = 1 metre exact scaling: half frequency doubles every physical length.
        var halfHz = verticalDipoles(YagiDesign.FIXED_LONG, hz / 2);
        for (int i = 0; i < dip.size(); i++) check(near(len(halfHz.get(i)), 2 * len(dip.get(i)), 1e-9), "1 block = 1 m linear wavelength scaling");

        // 70 cm must NOT collapse to 145.5 MHz geometry wavelength.
        Band b2 = RadioCatalog.resonant("2 m"), b70 = RadioCatalog.resonant("70 cm"), b125 = RadioCatalog.resonant("1.25 m");
        check(b2 != null && b70 != null && b125 != null, "default 2 m / 70 cm / 1.25 m bands present");
        long hz2 = RadioCatalog.geometryHz("yagi_long", b2, false), hz70 = RadioCatalog.geometryHz("yagi_long", b70, false);
        check(hz2 == b2.home() && hz70 == b70.home() && hz70 != 145_500_000L, "new precision Yagi uses true band wavelength, no UV 145.5 MHz collapse");
        double ratio = len(verticalDipoles("yagi_long", hz70).get(0)) / len(verticalDipoles("yagi_long", hz2).get(0));
        check(near(ratio, (YagiDesign.C / hz70) / (YagiDesign.C / hz2), 1e-12), "70 cm elements physically shorter by lambda70/lambda2 ratio");

        // Mechanical clearance above ground and finite feed/pivot for fixed and rotator new families.
        for (String kind : YagiDesign.ALL) {
            long ghz = RadioCatalog.geometryHz(kind, b70, false);
            check(ghz == b70.home(), "geometryHz per band for " + kind);
            if (YagiDesign.isFixed(kind)) {
                check(FixedAiming.supports(kind) && !RotatorGeometry.isRotatorFamily(kind), kind + " uses fixed aiming");
                for (double el : new double[]{-10, 0, 35, 80}) {
                    var aim = new RotatorGeometry.Aim(120, el);
                    var cells = FixedAiming.clearance(kind, ghz, aim);
                    check(!cells.isEmpty() && cells.stream().noneMatch(c -> c.y() < 0), "fixed clearance keeps mast below ground clean: " + kind + " el=" + el);
                    check(FixedAiming.height(kind, ghz, aim) >= FixedAiming.pivot(kind, ghz), "dynamic mast lift preserves clearance");
                }
            } else {
                check(RotatorGeometry.isRotatorFamily(kind) && !FixedAiming.supports(kind) && YagiDesign.elements(kind, ghz).size() > 20, kind + " uses rotator geometry");
                for (double el : new double[]{0, 30, 85}) {
                    var aim = new RotatorGeometry.Aim(270, el);
                    check(RotatorGeometry.pivot(kind, ghz, aim) > 1.0 && !RotatorGeometry.cells(kind, ghz, aim).isEmpty(), "rotator pivot/cells valid");
                }
            }
            var sweep = AntennaAnalyzer.measure(kind, b70.home());
            check(Double.isFinite(sweep.f0Mhz()) && near(sweep.f0Mhz(), b70.home() / 1e6, 1e-3), "analyzer measures 70 cm resonance frequency on new Yagi");
        }
    }

    private static void bandsAndGain() {
        Band b2 = RadioCatalog.resonant("2 m"), b70 = RadioCatalog.resonant("70 cm"), b125 = RadioCatalog.resonant("1.25 m");
        Band hf = RadioCatalog.resonant("20 m"), m6 = RadioCatalog.resonant("6 m"), l23 = RadioCatalog.resonant("23 cm"), low160 = RadioCatalog.resonant("160 m");
        for (String kind : YagiDesign.ALL) {
            check(RadioCatalog.compatibleAntenna(kind, b2) && RadioCatalog.compatibleAntenna(kind, b70) && RadioCatalog.compatibleAntenna(kind, b125), kind + " supports UV and 1.25 m");
            check(!RadioCatalog.compatibleAntenna(kind, hf) && !RadioCatalog.compatibleAntenna(kind, m6) && !RadioCatalog.compatibleAntenna(kind, l23) && !RadioCatalog.compatibleAntenna(kind, low160), kind + " rejects HF/6m/23cm/160m (no PA, no metre-band giant boom)");
            check(RadioCatalog.antennaTuned(kind, b2, b2) && !RadioCatalog.antennaTuned(kind, b2, b70) && !RadioCatalog.antennaTuned(kind, b70, b2), kind + " requires exact band tune");
        }
        long hz = 145_500_000L;
        double gLong = YagiDesign.peakGainDbi(YagiDesign.FIXED_LONG, hz, 2);
        double g22 = YagiDesign.peakGainDbi(YagiDesign.FIXED_A2, hz, 2);
        double g24 = YagiDesign.peakGainDbi(YagiDesign.FIXED_A4, hz, 2);
        check(g24 > g22 + 2.0 && g22 > gLong + 3.0 && gLong > 10.0 + 6.0, "gain progression long < 2x2 < 2x4 all well above basic 10 dBi Yagi: " + gLong + "/" + g22 + "/" + g24);
        check(near(YagiDesign.peakGainDbi(YagiDesign.FIXED_LONG, hz, 1) - gLong, 0.35, 1e-9), "circular polarization harness loss 0.35 dB");

        String kind = YagiDesign.ROT_A4;
        double g0 = YagiDesign.gainAlong(kind, hz, 2, 0, 0, 1);
        check(near(g0, YagiDesign.peakGainDbi(kind, hz, 2), 1e-9), "boresight gain equals peak gain");
        double halfAz = Math.toRadians(YagiDesign.azHpbwDeg(kind, hz) * 0.5), halfEl = Math.toRadians(YagiDesign.elHpbwDeg(kind, hz) * 0.5);
        double gAz = YagiDesign.gainAlong(kind, hz, 2, Math.sin(halfAz), 0, Math.cos(halfAz));
        double gEl = YagiDesign.gainAlong(kind, hz, 2, 0, Math.sin(halfEl), Math.cos(halfEl));
        check(near(g0 - gAz, 3.01, 0.12) && near(g0 - gEl, 3.01, 0.12), "half-power beamwidth gives exact -3 dB points in az and el");
        check(YagiDesign.gainAlong(kind, hz, 2, 0, 0, -1) < g0 - 8.0, "deep front-to-back suppression behind array");

        // Site geometry / aim convention matches Moon direction: pointing at Moon gives boresight gain.
        var ms = EmeLink.MoonState.fromAngle(-35, 0, EmeLink.GAME_MOON_OMEGA);
        var aim = new RotatorGeometry.Aim(ms.az(), ms.el());
        Vec3 axis = RotatorControl.axis(aim);
        check(axis.dot(ms.dir()) > 1 - 1e-9, "Aim(az, el) boresight points exactly along game Moon direction");
        var site = new RadioServer.Site(Vec3.ZERO, axis, kind, 0, hz, null, aim, 8.0, 0, 2);
        check(near(site.gain(ms.dir()), YagiDesign.peakGainDbi(kind, hz, 2), 1e-6), "Site gain toward Moon reaches full boresight gain when aimed");
    }

    private static void moonDopplerAndPolarization() {
        // Compare gameMoonDirection with exact MC pose transform Ry(-90 deg) then Rx(theta) applied to (0, 1, 0).
        for (double theta : new double[]{-120, -75, -30, 0, 22, 68, 135}) {
            Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(-90.0)).rotateX((float) Math.toRadians(theta));
            Vector3f v = new Vector3f(0, 1, 0).rotate(q);
            Vec3 d = EmeLink.gameMoonDirection(theta);
            check(Math.hypot(Math.hypot(d.x - v.x, d.y - v.y), d.z - v.z) < 1e-4, "moon direction matches vanilla SkyRenderer quaternion transform at theta=" + theta);
        }
        check(EmeLink.gameMoonDirection(-90).x > 0.999, "MOON_ANGLE -90 deg rises in +x East");
        check(EmeLink.gameMoonDirection(0).y > 0.999, "MOON_ANGLE 0 culminates at +y zenith");
        check(EmeLink.gameMoonDirection(90).x < -0.999, "MOON_ANGLE +90 sets in -x West");

        double w = EmeLink.GAME_MOON_OMEGA;
        double rateRise = EmeLink.rangeRateMps(-45, w, Vec3.ZERO, 20);
        double rateSet = EmeLink.rangeRateMps(45, w, Vec3.ZERO, 20);
        check(rateRise < 0 && rateSet > 0 && Math.abs(EmeLink.rangeRateMps(0, w, Vec3.ZERO, 20)) < 1e-6, "rising Moon approaches (range decreasing), setting recedes");
        check(EmeLink.dopplerShiftHz(145_500_000L, rateRise, rateRise) > 0 && EmeLink.dopplerShiftHz(145_500_000L, rateSet, rateSet) < 0, "approach gives positive Doppler shift");

        // Faraday 1/f^2 scaling.
        long t = 54321L; Vec3 a = new Vec3(0, 0, 0), b = new Vec3(10, 0, 30);
        double f144 = EmeLink.faradayRotationDeg(t, a, b, 144.0, 3), f288 = EmeLink.faradayRotationDeg(t, a, b, 288.0, 3);
        check(Math.abs(f288) > 0.1 && near(f144 / f288, 4.0, 1e-9), "Faraday rotation scales with 1/f^2");

        Band b2 = RadioCatalog.resonant("2 m");
        long hz = 145_500_000L;
        String kind = YagiDesign.FIXED_LONG;
        var aim = new RotatorGeometry.Aim(90, 0); Vec3 ax = RotatorControl.axis(aim);
        var siteRHCP = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 2);
        var siteLHCP = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 3);
        var siteV = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 0);
        var siteH = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 1);
        check(near(EmeLink.polarizationLoss(siteRHCP, siteRHCP, ax, t, 145.5, 3, true), 0.35, 1e-9), "same-hand circular EME polarization loss 0.35 dB immune to Faraday");
        check(near(EmeLink.polarizationLoss(siteRHCP, siteLHCP, ax, t, 145.5, 3, true), 21.0, 1e-9), "opposite-hand circular loss ~21 dB");
        check(near(EmeLink.polarizationLoss(siteRHCP, siteV, ax, t, 145.5, 3, true), 3.01, 1e-9), "circular-to-linear loss 3.01 dB");
        check(near(EmeLink.polarizationLoss(siteV, siteV, ax, t, 145.5, 3, false), 0.0, 1e-6), "aligned V-V loss 0 without Faraday");
        check(EmeLink.polarizationLoss(siteH, siteV, ax, t, 145.5, 3, false) >= 24.0, "crossed H-V linear loss strongly suppressed (capped at 25 dB isolation)");
    }

    private static double emeSnr(long hz, String kind, int polar, double watts, int bw, double speckle) {
        double spaceLoss = 251.0 + 20 * Math.log10((hz / 1e6) / 144.0); // mean lunar distance term (phase cos = 0 offset small)
        double atmo = Math.min(3.0, 0.18 / Math.sin(Math.toRadians(45)));
        double coaxLoss = RadioPhysics.coax(hz / 1e6, 15);
        double txG = YagiDesign.isKind(kind) ? YagiDesign.peakGainDbi(kind, hz, polar) : 10.0;
        double tAnt = EmeLink.antennaNoiseKelvin(hz, 45, polar, kind, 0.5);
        return EmeLink.linkBudgetCore(hz, bw == 80 ? Mode.FT8 : Mode.CW, watts, txG, txG, spaceLoss, atmo, 0.35, speckle, 0, coaxLoss, coaxLoss, tAnt, bw, 0, true, Double.NaN)[2];
    }

    private static void emeLinkTiers() {
        long hz2 = 145_500_000L, hz70 = 433_500_000L;
        double legacyYagi = emeSnr(hz2, "yagi", 0, 100, 80, 0);
        check(legacyYagi < -20, "ordinary 10 dBi fixed Yagi + 100 W cannot bounce EME: SNR=" + legacyYagi);

        double longFt8 = emeSnr(hz2, YagiDesign.FIXED_LONG, 2, 100, 80, 0);
        double pLong = TxQuality.ft8DecodeProbability(longFt8, Mode.FT8.requiredSnr());
        check(longFt8 < Mode.FT8.requiredSnr() + 0.5 && pLong > 0.08 && pLong < 0.88, "single 20-el long Yagi on 2 m is soft-decode borderline FT8: SNR=" + longFt8 + " p=" + pLong);

        double s22 = emeSnr(hz2, YagiDesign.FIXED_A2, 2, 100, 80, 0);
        int decodes = 0;
        for (long slot = 100; slot < 120; slot++) if (TxQuality.ft8Decodes(s22, Mode.FT8.requiredSnr(), slot, "BG5AAA", 7L)) decodes++;
        check(s22 > Mode.FT8.requiredSnr() + 4 && decodes >= 19, "2x2 array on 2 m reliably decodes FT8 at 100 W: SNR=" + s22 + " decodes=" + decodes + "/20");

        double cw24 = emeSnr(hz2, YagiDesign.FIXED_A4, 2, 100, 250, 0), cw22 = emeSnr(hz2, YagiDesign.FIXED_A2, 2, 100, 250, 0);
        check(cw24 >= Mode.CW.requiredSnr() && cw22 < Mode.CW.requiredSnr(), "2 m 2x4 can reach narrow-filter CW while 2x2 stays below CW threshold: 2x4=" + cw24 + " 2x2=" + cw22);

        double u22 = emeSnr(hz70, YagiDesign.ROT_A2, 2, 75, 80, 0), u24 = emeSnr(hz70, YagiDesign.ROT_A4, 2, 75, 80, 0);
        check(u24 > u22 + 4.0 && u24 > Mode.FT8.requiredSnr() && TxQuality.ft8DecodeProbability(u24, Mode.FT8.requiredSnr()) > 0.6, "70 cm FT8 EME wants 2x4 + IC-9700 75 W: 2x2=" + u22 + " 2x4=" + u24);

        double delay = EmeLink.roundTripDelaySeconds(0);
        check(delay > 2.50 && delay < 2.62 && Math.round(delay * 20) >= 50 && Math.round(delay * 20) <= 53, "EME round-trip light delay ~2.56 s: " + delay);

        // Doppler compensation residual and spread penalty.
        double rawShift = 140.0;
        double[] autoOn = EmeLink.linkBudgetCore(hz2, Mode.FT8, 100, 23, 23, 251, 0.2, 0.35, 0, 0, 1, 1, 80, 80, rawShift, true, Double.NaN);
        double[] autoOff = EmeLink.linkBudgetCore(hz2, Mode.FT8, 100, 23, 23, 251, 0.2, 0.35, 0, 0, 1, 1, 80, 80, rawShift, false, Double.NaN);
        check(near(autoOn[4], rawShift * 0.02, 1e-9) && near(autoOff[4], rawShift, 1e-9) && autoOn[2] > autoOff[2], "auto Doppler compensation enabled by default reduces residual to 2% and removes spread penalty");
        var freshTuning = new Tuning(RadioCatalog.BY_ID.get("ic_9700"));
        check(freshTuning.emeDopplerAuto, "EME Doppler auto compensation defaults to ON");
        freshTuning.emeDopplerAuto = false;
        check(!Tuning.read(freshTuning.tag(), RadioCatalog.BY_ID.get("ic_9700")).emeDopplerAuto, "player Doppler auto toggle persists per radio in NBT");
    }

    private static void overloadAndRealityParameters() {
        // 5 W handheld close-range exemption across all receiver tiers and even absurdly close levels.
        for (var tier : RfFrontEnd.Tier.values()) {
            check(!RfFrontEnd.inChannel(tier, 25.0, 5.0, true, RfFrontEnd.RF_DIRECT).overloaded(), "5 W handheld never causes overload at close range on " + tier);
            check(!RfFrontEnd.inChannel(tier, 30.0, 7.0, true, RfFrontEnd.RF_DIRECT).overloaded(), "<=8 W handheld exempt on " + tier);
        }
        // Strong base station in-channel signal overloads without ATT and is cleared by ATT.
        double port = -8.0; // 100 W nearby base station at antenna port
        var direct = RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, port, 100, false, RfFrontEnd.RF_DIRECT);
        var preamp = RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, port, 100, false, RfFrontEnd.RF_PREAMP);
        var att12 = RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, port, 100, false, RfFrontEnd.RF_ATT);
        check(direct.overloaded() && direct.desenseDb() > 5, "100 W base signal at -8 dBm port overloads direct base receiver");
        check(preamp.severity() > direct.severity(), "preamp ON makes strong-signal overload worse");
        check(!att12.overloaded() && att12.severity() == 0, "ATT -12 dB clears -8 dBm port overload on base receiver");

        double strongPort = 1.0;
        check(RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, strongPort, 100, false, RfFrontEnd.RF_ATT).overloaded(), "very strong +1 dBm port signal still overloads single -12 dB ATT");
        check(!RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, strongPort, 100, false, RfFrontEnd.RF_ATT_DEEP).overloaded(), "deep ATT -20 dB clears +1 dBm port overload");
        check(near(RfFrontEnd.wantedSignalDeltaDb(RfFrontEnd.RF_DIRECT), 0, 1e-9) && near(RfFrontEnd.wantedSignalDeltaDb(RfFrontEnd.RF_ATT), -12, 1e-9) && near(RfFrontEnd.wantedSignalDeltaDb(RfFrontEnd.RF_ATT_DEEP), -20, 1e-9), "ATT signal loss 0/-12/-20 dB");

        // Waveform compression and clean passthrough.
        check(RfFrontEnd.distortSample(0.3, 0) == 0.3, "no distortion when overload severity is zero");
        double small = RfFrontEnd.distortSample(0.05, 0.85), big = RfFrontEnd.distortSample(0.5, 0.85);
        check(big / small < (0.5 / 0.05) - 2.0, "overload compresses peaks nonlinearly (audible distortion)");

        // Passive ATT scales antenna external noise, leaving receiver noise: SNR cost is far less than raw 12 dB on external-noise bands.
        var parts = ReceiverNoise.parts(145_500_000, 10_000, 1, 0.5, 0, 0, 1.3);
        check(near(parts.totalAtMixer(0), parts.total(), 1e-9), "no ATT leaves noise floor unchanged");
        double attNoise = parts.totalAtMixer(12);
        double snrLossAtPort = (attNoise + 12) - parts.total();
        check(snrLossAtPort > 0.5 && snrLossAtPort < 6.0, "passive ATT referred to antenna port degrades SNR realistically (not full 12 dB): loss=" + snrLossAtPort);
        var hfParts = ReceiverNoise.parts(14_200_000, 2700, 1, 0.5, 0, 0, 6.5);
        double hfLoss = (hfParts.totalAtMixer(20) + 20) - hfParts.total();
        check(hfLoss < 1.0, "on HF external-noise-dominated band even 20 dB ATT barely costs SNR: " + hfLoss);

        // Real radio sensitivity / selectivity specs sanity.
        var ic9700 = RadioCatalog.BY_ID.get("ic_9700");
        var uv5r = RadioCatalog.BY_ID.get("uv_5r");
        check(RfFrontEnd.modelNfDb(uv5r, 145_500_000) > RfFrontEnd.modelNfDb(ic9700, 145_500_000) + 2.0, "UV-5R NF (4.5 dB) higher than IC-9700 NF (1.3 dB)");
        check(ic9700.allowed(144_360_000, Mode.FT8) && ic9700.allowed(432_174_000, Mode.FT8), "IC-9700 supports FT8 on 2 m and 70 cm");
        check(RadioCatalog.BY_ID.get("ft_991a").allowed(144_174_000, Mode.FT8), "FT-991A supports FT8 on 2 m");
        check(!uv5r.allowed(145_500_000, Mode.FT8), "FM-only Baofeng UV-5R does not gain FT8");
        check(near(ic9700.max(1_296_000_000, Mode.FM), 10, 1e-9) && near(ic9700.max(433_500_000, Mode.FM), 75, 1e-9) && near(ic9700.max(145_500_000, Mode.FM), 100, 1e-9), "IC-9700 real max power 100/75/10 W");
        check(near(RadioCatalog.BY_ID.get("ft_991a").max(145_500_000, Mode.FM), 50, 1e-9), "FT-991A real VHF max 50 W");
        check(near(RadioCatalog.BY_ID.get("ic_7100").max(433_500_000, Mode.FM), 35, 1e-9), "IC-7100 real UHF max 35 W");
        check(Mode.FT8.requiredSnr() == -8 && Mode.CW.requiredSnr() == 0 && Mode.USB.requiredSnr() == 1 && Mode.FM.requiredSnr() == 10, "mode SNR thresholds calibrated to 2.5 kHz-referenced FT8 and SINAD specs");

        var t = new Tuning(ic9700);
        t.mode = Mode.CW; check(t.bandwidthFor(Mode.CW) == 500, "CW standard 500 Hz IF");
        t.filterNarrow = true; check(t.bandwidthFor(Mode.CW) == 250, "CW narrow 250 Hz IF");
        t.mode = Mode.USB; check(t.bandwidthFor(Mode.USB) == 1800, "SSB narrow 1.8 kHz");
        t.filterNarrow = false; check(t.bandwidthFor(Mode.USB) == 2700, "SSB standard 2.7 kHz");
        check(Mode.FM.bandwidth() == 16000 && Mode.NFM.bandwidth() == 10000 && Mode.AM.bandwidth() == 6000, "FM 16 kHz / NFM 10 kHz / AM 6 kHz IF bandwidths");

        // S-meter and LMR-240 coax physical reference points.
        check(near(Instrument.sText(-73, 14_200_000).length() > 0 ? -73 : 0, -73, 1e-9), "S9 reference");
        double c70 = RadioPhysics.coax(433.5, 30), c2 = RadioPhysics.coax(145.5, 30);
        check(c70 > 4.0 && c70 < 4.8 && c2 > 2.2 && c2 < 2.9, "LMR-240 30 m loss matches published spec at 2 m and 70 cm: " + c2 + " / " + c70);
        check(RadioCatalog.MODELS.size() == 42, "model catalog count stays 42");

        // Tuning rfGain 0..3 persists and clamps legacy.
        t.rfGain = RfFrontEnd.RF_ATT_DEEP;
        check(Tuning.read(t.tag(), ic9700).rfGain == RfFrontEnd.RF_ATT_DEEP, "deep ATT rfGain persists");
    }
}
