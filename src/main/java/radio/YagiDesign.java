package radio;

import java.util.*;

/**
 * High-gain and array Yagi physical layouts. Pure Java (offline-testable, 1 block = 1 metre).
 *
 * <p>Every element length and spacing is computed from wavelength lambda = c / f (never hand-picked
 * block counts): driven dipole 0.475*lambda (velocity factor 0.95), reflector 0.502*lambda placed
 * 0.20*lambda behind driven, directors tapered from ~0.443*lambda to ~0.400*lambda with spacing
 * increasing from 0.21*lambda to 0.24*lambda. Cross-polarized driven elements (or full cross elements
 * on long-boom models) share the same boom and are phased by the harness. Peak gain follows physical
 * boom length in wavelengths plus array combining; beamwidth scales with aperture and stacking.
 */
public final class YagiDesign {
    public static final String FIXED_LONG = "yagi_long";
    public static final String FIXED_A2 = "yagi_array_2x2";
    public static final String FIXED_A4 = "yagi_array_2x4";
    public static final String ROT_LONG = "rotator_long";
    public static final String ROT_A2 = "rotator_array_2x2";
    public static final String ROT_A4 = "rotator_array_2x4";

    public static final Set<String> FIXED = Set.of(FIXED_LONG, FIXED_A2, FIXED_A4);
    public static final Set<String> ROT = Set.of(ROT_LONG, ROT_A2, ROT_A4);
    public static final Set<String> ALL = Set.of(FIXED_LONG, FIXED_A2, FIXED_A4, ROT_LONG, ROT_A2, ROT_A4);

    public static final double C = 299_792_458.0;
    private static final double STACK_LAMBDA = 1.15;
    private static final Map<String, List<AntennaGeometry.Rod>> CACHE = new HashMap<>();

    public static boolean isKind(String kind) { return ALL.contains(kind); }
    public static boolean isFixed(String kind) { return FIXED.contains(kind); }
    public static boolean isRotator(String kind) { return ROT.contains(kind); }

    public static String polarLabel(int mode) {
        return switch (mode) { case 1 -> "H 水平"; case 2 -> "RHCP"; case 3 -> "LHCP"; default -> "V 垂直"; };
    }

    /** Wavelength used for physical element dimensions for a given kind and frequency (no UV 145.5 collapse). */
    public static long dimensionHz(String kind, long hz) { return Math.max(10_000_000L, hz); }

    /** Base mast-to-pivot reference height in metres. */
    public static double pivotBase(String kind) {
        if (FIXED_LONG.equals(kind) || ROT_LONG.equals(kind)) return 4.5;
        return 5.5;
    }

    private static int elementCount(String kind) { return isLong(kind) ? 20 : 16; }
    private static boolean isLong(String kind) { return FIXED_LONG.equals(kind) || ROT_LONG.equals(kind); }
    private static int cols(String kind) { return FIXED_A4.equals(kind) || ROT_A4.equals(kind) ? 4 : FIXED_A2.equals(kind) || ROT_A2.equals(kind) ? 2 : 1; }
    private static int rows(String kind) { return cols(kind) == 1 ? 1 : 2; }

    private static synchronized List<AntennaGeometry.Rod> buildCached(String kind, long hz) {
        String key = kind + "@" + hz;
        var existing = CACHE.get(key);
        if (existing != null) return existing;
        List<AntennaGeometry.Rod> made = List.copyOf(build(kind, hz));
        if (CACHE.size() < 64) CACHE.put(key, made);
        return made;
    }

    public static List<AntennaGeometry.Rod> elements(String kind, long hz) { return buildCached(kind, dimensionHz(kind, hz)); }

    /** Local coordinates around sub-Yagi centre. For fixed kinds pivot plane is y=pivotBase; for rotator kinds y=0. */
    private static List<AntennaGeometry.Rod> build(String kind, long hz) {
        double lambda = C / hz;
        double yPivot = isFixed(kind) ? pivotBase(kind) : 0.0;
        boolean crossAll = isLong(kind);
        var rods = new ArrayList<AntennaGeometry.Rod>();

        int total = elementCount(kind), dirs = total - 2;
        double[] zLocal = new double[total]; // 0 = reflector, 1 = driven, 2.. = directors
        double[] lenLocal = new double[total];
        zLocal[0] = 0.20 * lambda; lenLocal[0] = 0.502 * lambda;
        zLocal[1] = 0.0; lenLocal[1] = 0.475 * lambda;
        double z = -0.10 * lambda;
        for (int k = 1; k <= dirs; k++) {
            if (k > 1) z -= (0.21 + 0.03 * (k / (double) dirs)) * lambda;
            zLocal[k + 1] = z;
            lenLocal[k + 1] = (0.445 - 0.045 * (k / (double) dirs)) * lambda;
        }
        double zMin = zLocal[total - 1], zMax = zLocal[0];
        double centreShift = (zMin + zMax) * 0.5;
        double boomHalf = (zMax - zMin) * 0.5 + 0.06 * lambda;
        double boomLen = 2 * boomHalf;

        int cols = cols(kind), rows = rows(kind);
        double s = STACK_LAMBDA * lambda;
        double zFrame = boomHalf - 0.30 * boomLen; // frame clamped on rear third of each boom

        if (cols == 1) {
            addSubYagi(rods, 0, yPivot, 0, zLocal, lenLocal, centreShift, boomHalf, crossAll);
            // Struts from cross hub down to mast head plus dark phasing box.
            rods.add(new AntennaGeometry.Rod(pt(-0.32, yPivot - 0.32, 0), pt(0, yPivot, 0.05), 0.04, "alloy"));
            rods.add(new AntennaGeometry.Rod(pt(0.32, yPivot - 0.32, 0), pt(0, yPivot, 0.05), 0.04, "alloy"));
            rods.add(new AntennaGeometry.Rod(pt(0, yPivot, zFrame - 0.14), pt(0, yPivot, zFrame + 0.14), 0.22, "seal"));
            // Guy wires from upper boom down to mast base anchor (physical 3 mm cable scaled to visible 14 mm rod).
            double anchorY = yPivot - (isFixed(kind) ? 1.6 : 1.2);
            for (int side = -1; side <= 1; side += 2) {
                rods.add(new AntennaGeometry.Rod(pt(0, yPivot, -boomHalf * 0.75), pt(side * 0.85, anchorY, 0.15), 0.014, "seal"));
                rods.add(new AntennaGeometry.Rod(pt(0, yPivot, boomHalf * 0.75), pt(side * 0.85, anchorY, 0.15), 0.014, "seal"));
            }
        } else {
            double minCx = -((cols - 1) / 2.0) * s, maxCx = ((cols - 1) / 2.0) * s;
            double minCy = yPivot - ((rows - 1) / 2.0) * s, maxCy = yPivot + ((rows - 1) / 2.0) * s;
            for (int c = 0; c < cols; c++) {
                double cx = (c - (cols - 1) / 2.0) * s;
                for (int r = 0; r < rows; r++) {
                    double cy = (r - (rows - 1) / 2.0) * s + yPivot;
                    addSubYagi(rods, cx, cy, 0, zLocal, lenLocal, centreShift, boomHalf, false);
                }
            }
            // Horizontal cross-booms carrying the rows.
            for (int r = 0; r < rows; r++) {
                double cy = (r - (rows - 1) / 2.0) * s + yPivot;
                rods.add(new AntennaGeometry.Rod(pt(minCx - 0.45, cy, zFrame), pt(maxCx + 0.45, cy, zFrame), 0.09, "alloy"));
            }
            // Outer perimeter tie bars and central spine to the yoke/head.
            double yLo = minCy - 0.35, yHi = maxCy + 0.35, xLo = minCx - 0.35, xHi = maxCx + 0.35;
            rods.add(new AntennaGeometry.Rod(pt(xLo, yLo, zFrame), pt(xLo, yHi, zFrame), 0.075, "alloy"));
            rods.add(new AntennaGeometry.Rod(pt(xHi, yLo, zFrame), pt(xHi, yHi, zFrame), 0.075, "alloy"));
            rods.add(new AntennaGeometry.Rod(pt(0, yLo - 0.2, zFrame), pt(0, yHi + 0.2, zFrame), 0.085, "alloy"));
            // Diagonal braces down toward the mast head below the array plane.
            double braceBottomY = yPivot - (isFixed(kind) ? 1.7 : 1.2);
            rods.add(new AntennaGeometry.Rod(pt(xLo + 0.2, yLo, zFrame), pt(-0.25, braceBottomY, 0), 0.04, "silver"));
            rods.add(new AntennaGeometry.Rod(pt(xHi - 0.2, yLo, zFrame), pt(0.25, braceBottomY, 0), 0.04, "silver"));
            // Central phase/power divider box and coax feed harness to each sub-Yagi feed point.
            rods.add(new AntennaGeometry.Rod(pt(0, yPivot, zFrame - 0.18), pt(0, yPivot, zFrame + 0.18), 0.28, "seal"));
            for (int c = 0; c < cols; c++) {
                double cx = (c - (cols - 1) / 2.0) * s;
                for (int r = 0; r < rows; r++) {
                    double cy = (r - (rows - 1) / 2.0) * s + yPivot;
                    double zDe = zLocal[1] - centreShift;
                    rods.add(new AntennaGeometry.Rod(pt(cx, cy, zDe), pt(0, yPivot, zFrame + 0.1), 0.018, "dark"));
                }
            }
        }
        return rods;
    }

    private static void addSubYagi(List<AntennaGeometry.Rod> out, double cx, double cy, double zOffset,
                                   double[] zLocal, double[] lenLocal, double centreShift, double boomHalf, boolean crossAll) {
        int total = zLocal.length;
        // Boom along local z (front = -z), centered on the sub-Yagi origin; elements below use zLocal - centreShift
        // so reflector/directors and the boom share the same centre (do NOT shift the boom by centreShift again).
        out.add(new AntennaGeometry.Rod(pt(cx, cy, zOffset + boomHalf), pt(cx, cy, zOffset - boomHalf), 0.05, "alloy"));
        for (int i = 0; i < total; i++) {
            double zz = zOffset + zLocal[i] - centreShift, l = lenLocal[i];
            // Primary vertical plane elements (same orientation family as existing yagi).
            out.add(new AntennaGeometry.Rod(pt(cx, cy - l / 2, zz), pt(cx, cy + l / 2, zz), 0.026, "silver"));
            if (crossAll || i == 1) {
                // Cross-polarization elements: full cross on long-boom models, crossed driven element on arrays.
                out.add(new AntennaGeometry.Rod(pt(cx - l / 2, cy, zz), pt(cx + l / 2, cy, zz), 0.026, "silver"));
            }
        }
    }

    private static AntennaGeometry.Point pt(double x, double y, double z) { return new AntennaGeometry.Point(x, y, z); }

    /** Physical boom rod length (metres) measured from the generated boom geometry. */
    public static double boomLengthMetres(String kind, long hz) {
        for (var r : elements(kind, hz)) {
            if (r.material().equals("alloy") && Math.abs(r.b().z() - r.a().z()) > 1e-6 && Math.abs(r.a().x() - r.b().x()) < 1e-6 && Math.abs(r.a().y() - r.b().y()) < 1e-6) {
                return Math.hypot(r.b().z() - r.a().z(), 0);
            }
        }
        return C / dimensionHz(kind, hz);
    }

    public static double boomWavelengths(String kind, long hz) { return boomLengthMetres(kind, hz) / (C / dimensionHz(kind, hz)); }

    /** Single Yagi peak gain (dBi) from physical boom length in wavelengths (DL6WU-class taper). */
    public static double singleGainDbi(String kind, long hz) { return 12.8 + 9.6 * Math.log10(Math.max(0.3, boomWavelengths(kind, hz))); }

    /** Broadside array gain (dBi) before coax, with combining loss and circular harness loss. */
    public static double peakGainDbi(String kind, long hz, int polarMode) {
        double g;
        if (isLong(kind)) g = singleGainDbi(kind, hz);
        else {
            int n = cols(kind) * rows(kind);
            double combiningLoss = n >= 8 ? 0.75 : 0.55;
            g = singleGainDbi(kind, hz) + 10 * Math.log10(n) - combiningLoss;
        }
        if (polarMode >= 2) g -= 0.35;
        return g;
    }

    /** Full half-power beamwidth (degrees) for azimuth and elevation cross-sections. */
    public static double azHpbwDeg(String kind, long hz) {
        double single = 48.0 / Math.sqrt(boomWavelengths(kind, hz));
        int cols = cols(kind);
        return cols == 1 ? single : Math.clamp(single * Math.pow(cols, -0.72), 3.0, 90);
    }

    public static double elHpbwDeg(String kind, long hz) {
        double single = 48.0 / Math.sqrt(boomWavelengths(kind, hz));
        int rows = rows(kind);
        return rows == 1 ? single : Math.clamp(single * Math.pow(rows, -0.72), 3.0, 90);
    }

    private static final double REF_HP_THETA = findReferenceHalfPowerAngle();
    private static double findReferenceHalfPowerAngle() {
        double lo = 0.01, hi = 1.5;
        for (int i = 0; i < 40; i++) {
            double mid = (lo + hi) * 0.5;
            if (RadioPhysics.yagi(Math.cos(mid), false) - 10.0 > -3.01) lo = mid; else hi = mid;
        }
        return (lo + hi) * 0.5;
    }

    /**
     * Gain (dBi) toward an off-boresight direction expressed by azimuth/elevation angular offsets (radians).
     * Uses the calibrated array-factor shape with elliptical aperture compression and exact peak normalization.
     */
    public static double gainDb(String kind, long hz, int polarMode, double azOffRad, double elOffRad) {
        double halfAz = Math.toRadians(azHpbwDeg(kind, hz) * 0.5), halfEl = Math.toRadians(elHpbwDeg(kind, hz) * 0.5);
        double r = Math.hypot(azOffRad / halfAz, elOffRad / halfEl);
        return fromNormalizedAngle(kind, hz, polarMode, r);
    }

    /**
     * Gain (dBi) for a direction given in antenna-local direction cosines (cx = right, cy = up, cz = boresight).
     * Singularity-free over the full sphere including directly behind the array (cz = -1).
     */
    public static double gainAlong(String kind, long hz, int polarMode, double cx, double cy, double cz) {
        double theta = Math.acos(Math.clamp(cz, -1, 1));
        double phi = Math.atan2(cy, cx);
        double halfAz = Math.toRadians(azHpbwDeg(kind, hz) * 0.5), halfEl = Math.toRadians(elHpbwDeg(kind, hz) * 0.5);
        double cosP = Math.cos(phi), sinP = Math.sin(phi);
        double ellipseRadius = 1.0 / Math.hypot(cosP / halfAz, sinP / halfEl);
        return fromNormalizedAngle(kind, hz, polarMode, theta / ellipseRadius);
    }

    private static double fromNormalizedAngle(String kind, long hz, int polarMode, double r) {
        double theta = Math.min(Math.PI, r * REF_HP_THETA);
        return peakGainDbi(kind, hz, polarMode) + (RadioPhysics.yagi(Math.cos(theta), false) - 10.0);
    }

    /** Driven-element feed point in local coordinates (same coordinate frame as elements(kind,hz)). */
    public static AntennaGeometry.Point localFeed(String kind, long hz) {
        double y = isFixed(kind) ? pivotBase(kind) : 0.0;
        // Driven element (index 1) after centreShift: compute from positions rather than guessing.
        double lambda = C / dimensionHz(kind, hz);
        int dirs = elementCount(kind) - 2;
        double zMin = -0.10 * lambda - sumDirs(dirs, lambda), zMax = 0.20 * lambda;
        double zDe = -(zMin + zMax) * 0.5;
        return new AntennaGeometry.Point(0, y, zDe);
    }

    private static double sumDirs(int dirs, double lambda) {
        double sum = 0;
        for (int k = 2; k <= dirs; k++) sum += (0.21 + 0.03 * (k / (double) dirs)) * lambda;
        return sum;
    }

    private YagiDesign() {}
}
