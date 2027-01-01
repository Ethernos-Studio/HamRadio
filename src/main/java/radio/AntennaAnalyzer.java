package radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** Swept-VSWR model: a series-resonant RLC equivalent, so bandwidth and the resonance point follow from Q. */
public final class AntennaAnalyzer {
    /** 一个扫频点：频率 MHz、驻波比、以及该点的实测阻抗 R+jX（欧姆）——现实 VNA 的核心读数。 */
    public record Point(double mhz, double swr, double reOhm, double reactOhm) {}

    public record Sweep(String kind, String label, double f0Mhz, double bestMhz, double bestSwr,
                        double bandwidthMhz, double q, double frontToBack, List<Point> points) {}

    static double q(String kind) {
        if (kind == null) return 8;
        return switch (kind) {
            case "rubber_duck" -> 2.5;
            case "portable_yagi" -> 8;
            case "yagi", RotatorGeometry.KIND -> 12;
            case "horizontal_dipole" -> 10;
            case "inverted_v" -> 6;
            case "inverted_v_160" -> 4;
            case "upright_v" -> 10;
            case "gp" -> 8;
            case "uv_antenna" -> 12;
            case "microwave_dish" -> 30;
            default -> YagiDesign.isKind(kind) ? 16 : 8;
        };
    }

    /** 简化天线阻抗模型（50 Ω 系统参照）：谐振点 R≈50 Ω、X=0（完全匹配）；失谐时电抗按
     *  归一化电抗 x=q·(f/f₀−f₀/f) 增长，辐射电阻随失谐缓升（现实趋势）。SWR 由该阻抗推导，
     *  与仪表显示的 R/X 完全自洽——这正是现实 VNA 的工作方式。 */
    public static double[] impedance(double q, double f0Mhz, double mhz) {
        if (f0Mhz <= 0 || mhz <= 0) return new double[]{50, 0};
        double x = q * (mhz / f0Mhz - f0Mhz / mhz);
        return new double[]{50 * (1 + 1.5 * x * x), 50 * x};
    }

    public static double swr(double q, double f0Mhz, double mhz) {
        if (f0Mhz <= 0 || mhz <= 0) return 99;
        double[] z = impedance(q, f0Mhz, mhz);
        double gr = z[0] - 50, gi = z[1];
        double nr = z[0] + 50;
        double g = Math.hypot(gr, gi) / Math.hypot(nr, gi);
        return (1 + g) / Math.max(1e-3, 1 - g);
    }

    public static Sweep measure(String kind, long hz) {
        var band = RadioCatalog.band(hz);
        long geometry = YagiDesign.isKind(kind) ? RadioCatalog.geometryHz(kind, band != null ? band : RadioCatalog.resonant("2 m"), false) : RadioCatalog.geometryFrequency(hz);
        double f0 = geometry / 1e6;
        double q = q(kind);
        List<Point> points = new ArrayList<>(81);
        double bestSwr = 99, bestMhz = f0, low = 0, high = 0;
        boolean inBand = false;
        for (int i = 0; i < 81; i++) {
            double mhz = f0 * (0.9 + 0.2 * i / 80.0);
            double v = swr(q, f0, mhz);
            double[] z = impedance(q, f0, mhz);
            points.add(new Point(round(mhz, 4), round(v, 2), round(z[0], 1), round(z[1], 1)));
            if (v < bestSwr) { bestSwr = v; bestMhz = mhz; }
            if (v <= 2.0) { if (!inBand) { inBand = true; low = mhz; } high = mhz; }
            else inBand = false;
        }
        double bandwidth = high > low ? round(high - low, 4) : 0;
        boolean portable = kind != null && kind.contains("portable");
        double ftb = YagiDesign.isKind(kind) ? round(18 + 3.0 * Math.log10(YagiDesign.boomWavelengths(kind, geometry)), 1)
            : (kind != null && (kind.equals("yagi") || kind.equals("portable_yagi"))) ? round(RadioPhysics.yagiFrontToBack(portable), 1) : 0;
        return new Sweep(kind == null ? "" : kind, label(kind), round(f0, 4), round(bestMhz, 4), round(bestSwr, 2),
            bandwidth, q, ftb, List.copyOf(points));
    }

    static String label(String kind) {
        if (kind == null) return "未接天线";
        return switch (kind) {
            case "yagi" -> "固定八木";
            case "yagi_long" -> "长梁多单元固定八木";
            case "yagi_array_2x2" -> "2×2 固定八木阵列";
            case "yagi_array_2x4" -> "2×4 固定八木阵列";
            case "rotator_long" -> "长梁云台八木";
            case "rotator_array_2x2" -> "2×2 云台八木阵列";
            case "rotator_array_2x4" -> "2×4 云台八木阵列";
            case "portable_yagi" -> "便携八木";
            case "rubber_duck" -> "胶棒天线";
            case "horizontal_dipole" -> "水平偶极";
            case "inverted_v" -> "倒 V";
            case "inverted_v_160" -> "160 m 倒 V";
            case "upright_v" -> "正 V";
            case "gp" -> "GP 地网";
            case "uv_antenna" -> "UV 双段";
            case "microwave_dish" -> "抛物面";
            default -> RotatorGeometry.KIND.equals(kind) ? "云台八木" : kind;
        };
    }

    static void send(ServerPlayer p, String kind, long hz) { send(p, kind, hz, "sweep"); }

    /** op "sweep" = 手持分析仪；op "vna" = 矢量网络分析仪（界面不同）。 */
    static void send(ServerPlayer p, String kind, long hz, String op) {
        if (!ServerPlayNetworking.canSend(p, Packets.State.TYPE)) return;
        Sweep s = measure(kind, hz);
        JsonObject o = new JsonObject();
        o.addProperty("kind", s.kind());
        o.addProperty("label", s.label());
        o.addProperty("f0", s.f0Mhz());
        o.addProperty("bestMhz", s.bestMhz());
        o.addProperty("bestSwr", s.bestSwr());
        o.addProperty("bandwidth", s.bandwidthMhz());
        o.addProperty("q", s.q());
        o.addProperty("ftb", s.frontToBack());
        JsonArray pts = new JsonArray();
        for (Point pt : s.points()) {
            JsonArray one = new JsonArray();
            one.add(pt.mhz());
            one.add(pt.swr());
            one.add(pt.reOhm());
            one.add(pt.reactOhm());
            pts.add(one);
        }
        o.add("points", pts);
        ServerPlayNetworking.send(p, new Packets.State(op, RadioServer.JSON.toJson(o)));
    }

    private static double round(double v, int digits) {
        double s = Math.pow(10, digits);
        return Math.round(v * s) / s;
    }

    private AntennaAnalyzer() {}
}
