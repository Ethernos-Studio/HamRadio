package radio;

/** Pure transmit-side audio ALC, PA thermal inertia, TOT and FT8 decode helpers. */
public final class TxQuality {
    public static final double FT8_SNR_BW_HZ = 80.0, FT8_REF_BW_HZ = 2500.0;

    /** Microphone drive in dB relative to nominal mic level. */
    public static double micDriveDb(int micGain) { return micGain <= 0 ? -5.0 : micGain >= 2 ? 5.5 : 0.0; }

    /** ALC overdrive above the nominal limiting knee, in dB. */
    public static double alcOverdriveDb(int micGain, double peakLinear) {
        double peakDb = 20 * Math.log10(Math.max(1e-4, Math.min(1.5, peakLinear)));
        return Math.max(0, peakDb + micDriveDb(micGain) - (-4.0));
    }

    /**
     * Out-of-band SSB splatter level relative to the transmitter's on-channel signal at the same receiver.
     * Returns relative dB offset from on-channel level (negative), 0 for no splatter.
     */
    public static double splatterRelativeDb(double overdriveDb, double separationHz) {
        if (overdriveDb <= 0.2 || separationHz < 1200 || separationHz > 9000) return -100;
        // Third/fifth-order voice products cluster within +/-3.2 kHz and fall off steeply beyond (units: kHz).
        double spacingKhz = separationHz / 1000.0;
        double skirtDb = spacingKhz <= 3.2 ? 6.0 * Math.max(0, spacingKhz - 1.3) : 9.5 + 6.0 * (spacingKhz - 3.2);
        return Math.max(-70, -40 + 3.4 * Math.min(10, overdriveDb) - skirtDb);
    }

    /** Effective RF bandwidth multiplier of an overdriven FM/NFM transmitter (excess frequency deviation splatter). */
    public static double fmDeviationSpread(int modeBandwidth, double overdriveDb) {
        return overdriveDb <= 0.2 ? modeBandwidth : Math.min(modeBandwidth * 2.2, modeBandwidth * (1 + 0.22 * overdriveDb));
    }

    /**
     * First-order PA junction temperature state (0..1.5). time constants in seconds.
     * Full power continuous TX reaches thermal protection (heat > 0.65) after roughly 35 s handheld / 90 s base.
     */
    public static double updateHeat(double heat, double ratedFraction, double dtSeconds, boolean portable) {
        double duty = Math.clamp(ratedFraction, 0, 1.3);
        double capacity = portable ? 36.0 : 95.0;
        double next = duty > 0.02 ? heat + duty * duty * dtSeconds / capacity : heat - dtSeconds / (portable ? 38.0 : 65.0);
        return Math.clamp(next, 0, 1.5);
    }

    /** Thermal power scale after sustained heating. */
    public static double thermalScale(double heat) { return heat <= 0.65 ? 1.0 : Math.clamp(1.0 - (heat - 0.65) * 0.85, 0.4, 1.0); }

    /** Convert model SNR measured in FT8's 80 Hz noise bandwidth to WSJT-X's 2500 Hz reference. */
    public static int ft8ReportDb(double snrIn80Hz) { return (int) Math.round(snrIn80Hz - 10 * Math.log10(FT8_REF_BW_HZ / FT8_SNR_BW_HZ)); }

    /** Soft LDPC+OSD decoding probability curve near threshold (centered ~1.1 dB below nominal threshold). */
    public static double ft8DecodeProbability(double snrIn80Hz, double threshold80Hz) {
        return 1.0 / (1.0 + Math.exp(-(snrIn80Hz - (threshold80Hz - 1.1)) / 1.25));
    }

    /** Deterministic soft decode trial so every packet in the same slot makes the same decode decision. */
    public static boolean ft8Decodes(double snrIn80Hz, double threshold80Hz, long slot, String sender, long receiverSeed) {
        double p = ft8DecodeProbability(snrIn80Hz, threshold80Hz);
        if (p >= 0.999) return true;
        if (p <= 0.001) return false;
        long z = (slot * 0x9E3779B97F4A7C15L) ^ ((long) sender.hashCode() * 0xC2B2AE3D27D4EB4FL) ^ (receiverSeed * 0x165667B19E3779F9L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        double u = ((z ^ (z >>> 31)) >>> 11) * 0x1.0p-53;
        return u < p;
    }

    /** Deterministic FT8 sub-carrier audio offset (Hz) for a station in a 2.4 kHz waterfall (400..2800 Hz on 50 Hz grid). */
    public static int ft8AudioOffset(String sender) {
        int h = Math.abs(sender.hashCode());
        return 400 + (h % 49) * 50;
    }
    private TxQuality() {}
}
