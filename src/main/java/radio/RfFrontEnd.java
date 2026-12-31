package radio;

import java.util.Set;

/**
 * Receiver front-end blocking, intermodulation, in-channel overload and FM capture model.
 *
 * <p>Front-end overload thresholds are referred to the signal power at the receiver antenna port (dBm).
 * Preamp lowers the overload point but reduces effective noise figure; the input attenuator raises the
 * overload point at the cost of signal-to-noise ratio. Small handheld transceivers (e.g. 5 W HTs at close
 * range) are exempt from causing in-channel overload so local HT-to-HT QSOs need no attenuator.
 */
public final class RfFrontEnd {
    public static final int RF_DIRECT = 0, RF_PREAMP = 1, RF_ATT = 2, RF_ATT_DEEP = 3;
    /** Handheld transmitters at or below this power never overload a receiver by themselves. */
    public static final double SMALL_HANDHELD_EXEMPT_WATTS = 8.0;

    /** Per-model receiver selectivity / dynamic range class. */
    public enum Tier {
        /** Low-cost direct-conversion / single-band handhelds (Baofeng, Quansheng class). */
        CHEAP_HANDHELD(-34.0, 0.0),
        /** Better handheld receivers with decent selectivity. */
        HANDHELD(-26.0, 0.0),
        /** Standard mobile / HF base stations. */
        BASE(-20.0, 1.0),
        /** High dynamic-range HF base stations (IC-7610, TS-890S, FTDX101D class). */
        PREMIUM_BASE(-12.0, 2.0);

        final double overloadDbm;
        final double premiumWeight;
        Tier(double overloadDbm, double premiumWeight) { this.overloadDbm = overloadDbm; this.premiumWeight = premiumWeight; }
    }

    private static final Set<String> PREMIUM = Set.of("ic_7610", "ic_7760", "ts_890s", "ts_990s", "ftdx101d");
    static final Set<String> CHEAP = Set.of("uv_5r", "uv_k5", "uv_k6", "ic_t10", "ic_v86", "ic_u86", "ft_4xr", "ft_25r");

    public static Tier tierOf(String modelId, boolean handheld) {
        if (PREMIUM.contains(modelId)) return Tier.PREMIUM_BASE;
        if (handheld) return CHEAP.contains(modelId) ? Tier.CHEAP_HANDHELD : Tier.HANDHELD;
        return Tier.BASE;
    }

    /** Intrinsic receiver noise figure (dB, preamp off) by radio class and frequency band. */
    public static double modelNfDb(RadioCatalog.Model m, long hz) {
        if (m == null) return 0.8;
        if (m.handheld()) {
            if (CHEAP.contains(m.id())) return hz > 30_000_000 ? 4.5 : 7.0;
            return hz > 30_000_000 ? 2.6 : 6.0;
        }
        if (hz > 30_000_000) return switch (m.id()) {
            case "ic_9700", "ft_991a", "ic_905", "ic_7100" -> 1.3;
            default -> 1.8;
        };
        return 6.5;
    }

    public record FrontResult(double noiseRiseDb, double spurDbm, boolean overloaded) {
        public static final FrontResult CLEAN = new FrontResult(0, -300, false);
    }

    /** Off-channel blocking threshold shift from preamp / attenuator at the antenna port. */
    private static double attHeadroomDb(int rfGain) {
        return rfGain == RF_PREAMP ? -10.0 : rfGain == RF_ATT ? 12.0 : rfGain == RF_ATT_DEEP ? 20.0 : 0.0;
    }

    /**
     * Off-channel blocking (desense) and third-order intermodulation spur estimate.
     *
     * @param strongestOff strongest off-channel signal at the receiver antenna port (dBm), -300 if none
     * @param secondOff second strongest off-channel signal (dBm), -300 if none
     * @param rfGain 0 direct, 1 preamp on, 2 attenuator (-12 dB), 3 deep attenuator (-20 dB)
     */
    public static FrontResult blocking(Tier tier, double strongestOff, double secondOff, int rfGain) {
        double threshold = tier.overloadDbm + attHeadroomDb(rfGain);
        double excess = strongestOff - threshold;
        if (excess <= -4.0 && secondOff < -300) return FrontResult.CLEAN;
        double noiseRise = Math.max(0, (excess + 4.0) * 1.6);
        double spur = -300;
        if (secondOff > -200) {
            double ip3 = threshold + 22; // antenna-port-referred third-order intercept estimate
            spur = 2 * strongestOff + secondOff - 3 * ip3;
            noiseRise += Math.max(0, (spur - (-135.0)) * 0.25);
        }
        boolean overloaded = excess > 0;
        return new FrontResult(Math.min(45, noiseRise), spur, overloaded);
    }

    /** Signal attenuation applied to wanted signal by the input attenuator; preamp adds 0 dB on signal (NF handled in noise). */
    public static double wantedSignalDeltaDb(int rfGain) { return rfGain == RF_ATT ? -12.0 : rfGain == RF_ATT_DEEP ? -20.0 : 0.0; }

    /** Additional effective noise figure penalty (positive worsens, negative improves SNR), preamp gives ~2 dB NF gain when not overloaded. */
    public static double preampNoiseDeltaDb(int rfGain, boolean overloaded) {
        if (rfGain == RF_PREAMP) return overloaded ? 0.5 : -2.0;
        return 0.0;
    }

    /** In-channel overload threshold referred to receiver antenna port (dBm), including ATT headroom. */
    public static double overloadThresholdDbm(Tier tier, int rfGain) {
        double direct = switch (tier) {
            case CHEAP_HANDHELD -> -22.0;
            case HANDHELD -> -20.0;
            case BASE -> -16.0;
            case PREMIUM_BASE -> -10.0;
        };
        return direct + attHeadroomDb(rfGain);
    }

    public record Overload(boolean overloaded, double severity, double desenseDb) {
        public static final Overload CLEAN = new Overload(false, 0.0, 0.0);
    }

    /**
     * In-channel overload caused by the very signal being received (before passive ATT).
     * Exempts small handhelds (<=8 W, covering 5 W HTs at close range). severity drives waveform distortion;
     * desenseDb penalizes demodulated SNR until ATT is engaged or the signal drops below threshold.
     */
    public static Overload inChannel(Tier tier, double portDbm, double sourceWatts, boolean sourceHandheld, int rfGain) {
        if (!Double.isFinite(portDbm) || portDbm < -200.0) return Overload.CLEAN;
        if (sourceHandheld && sourceWatts <= SMALL_HANDHELD_EXEMPT_WATTS) return Overload.CLEAN;
        double excess = portDbm - overloadThresholdDbm(tier, rfGain);
        if (excess <= -1.0) return Overload.CLEAN;
        double severity = Math.clamp((excess + 1.0) / 18.0, 0.0, 1.0);
        double penalty = Math.min(28.0, severity * 28.0);
        return new Overload(excess > 0, severity, penalty);
    }

    /** Nonlinear RF/IF compression curve applied to received audio when front end is overloaded. */
    public static double distortSample(double x, double severity) {
        if (severity <= 0.001 || !Double.isFinite(x)) return x;
        double drive = 1.0 + 11.0 * Math.clamp(severity, 0, 1);
        return Math.tanh(x * drive) / Math.tanh(drive) * Math.min(1.0, 1.15 / (1.0 + 0.8 * severity));
    }

    /**
     * Effective noise-plus-interference power (dBm) after FM capture effect.
     * Within ~10 dB protection ratio two FM carriers capture-lock onto the stronger one; equal-power carriers interfere harshly.
     */
    public static double fmEffectiveNoiseDbm(double wantedDbm, double totalInterferenceDbm, double strongestOtherDbm, double thermalNoiseDbm) {
        if (totalInterferenceDbm < -250 || strongestOtherDbm < -250) return thermalNoiseDbm;
        double ratio = wantedDbm - strongestOtherDbm;
        if (ratio >= 8.0) {
            double suppressedOther = strongestOtherDbm - Math.min(32, 2.4 * ratio);
            double weakerRest = sumOther(totalInterferenceDbm, strongestOtherDbm);
            return RadioPhysics.addDbm(thermalNoiseDbm, RadioPhysics.addDbm(suppressedOther, weakerRest));
        }
        double instability = Math.min(26.0, (8.0 - ratio) * 2.4);
        return RadioPhysics.addDbm(thermalNoiseDbm, totalInterferenceDbm + instability);
    }

    private static double sumOther(double totalDbm, double strongestDbm) {
        double linear = Math.pow(10, totalDbm / 10) - Math.pow(10, strongestDbm / 10);
        return linear <= 1e-12 ? -300 : 10 * Math.log10(linear);
    }
    private RfFrontEnd() {}
}
