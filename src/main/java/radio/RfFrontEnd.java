package radio;

import java.util.Set;

/**
 * Receiver front-end blocking, intermodulation and FM capture model.
 *
 * <p>Front-end overload thresholds are referred to the signal power at the receiver antenna port (dBm).
 * Preamp lowers the overload point but reduces effective noise figure; the input attenuator raises the
 * overload point at the cost of signal-to-noise ratio.
 */
public final class RfFrontEnd {
    public static final int RF_DIRECT = 0, RF_PREAMP = 1, RF_ATT = 2;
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
    private static final Set<String> CHEAP = Set.of("uv_5r", "uv_k5", "uv_k6", "ic_t10", "ic_v86", "ic_u86", "ft_4xr", "ft_25r");

    public static Tier tierOf(String modelId, boolean handheld) {
        if (PREMIUM.contains(modelId)) return Tier.PREMIUM_BASE;
        if (handheld) return CHEAP.contains(modelId) ? Tier.CHEAP_HANDHELD : Tier.HANDHELD;
        return Tier.BASE;
    }

    public record FrontResult(double noiseRiseDb, double spurDbm, boolean overloaded) {
        public static final FrontResult CLEAN = new FrontResult(0, -300, false);
    }

    /**
     * Off-channel blocking (desense) and third-order intermodulation spur estimate.
     *
     * @param strongestOff strongest off-channel signal at the receiver antenna port (dBm), -300 if none
     * @param secondOff second strongest off-channel signal (dBm), -300 if none
     * @param rfGain 0 direct, 1 preamp on, 2 attenuator (-12 dB)
     */
    public static FrontResult blocking(Tier tier, double strongestOff, double secondOff, int rfGain) {
        double threshold = tier.overloadDbm + (rfGain == RF_PREAMP ? -10 : rfGain == RF_ATT ? 12 : 0);
        double excess = strongestOff - threshold;
        if (excess <= -4.0 && secondOff < -300) return FrontResult.CLEAN;
        // Desense soft knee: starts 4 dB below the hard overload point, then rises ~1.6 dB per dB.
        double noiseRise = Math.max(0, (excess + 4.0) * 1.6);
        // Two strong off-channel carriers create third-order products around 2*f1 - f2; model its level relative to IM intercept.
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
    public static double wantedSignalDeltaDb(int rfGain) { return rfGain == RF_ATT ? -12.0 : 0.0; }

    /** Additional effective noise figure penalty (positive worsens, negative improves SNR), preamp gives ~2 dB NF gain when not overloaded. */
    public static double preampNoiseDeltaDb(int rfGain, boolean overloaded) {
        if (rfGain == RF_PREAMP) return overloaded ? 0.5 : -2.0;
        return 0.0;
    }

    /**
     * Effective noise-plus-interference power (dBm) after FM capture effect.
     * Within ~10 dB protection ratio two FM carriers capture-lock onto the stronger one; equal-power carriers interfere harshly.
     */
    public static double fmEffectiveNoiseDbm(double wantedDbm, double totalInterferenceDbm, double strongestOtherDbm, double thermalNoiseDbm) {
        if (totalInterferenceDbm < -250 || strongestOtherDbm < -250) return thermalNoiseDbm;
        double ratio = wantedDbm - strongestOtherDbm;
        if (ratio >= 8.0) {
            // Stronger carrier captures: weaker dominant interferer suppressed; remaining weaker interferers add normally.
            double suppressedOther = strongestOtherDbm - Math.min(32, 2.4 * ratio);
            double weakerRest = sumOther(totalInterferenceDbm, strongestOtherDbm);
            return RadioPhysics.addDbm(thermalNoiseDbm, RadioPhysics.addDbm(suppressedOther, weakerRest));
        }
        // Below ~8 dB protection ratio capture lock is unstable: clicks and mixing raise effective interference.
        double instability = Math.min(26.0, (8.0 - ratio) * 2.4);
        return RadioPhysics.addDbm(thermalNoiseDbm, totalInterferenceDbm + instability);
    }

    private static double sumOther(double totalDbm, double strongestDbm) {
        double linear = Math.pow(10, totalDbm / 10) - Math.pow(10, strongestDbm / 10);
        return linear <= 1e-12 ? -300 : 10 * Math.log10(linear);
    }
    private RfFrontEnd() {}
}
