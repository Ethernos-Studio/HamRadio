package radio.audio;

/**
 * Impulse noise blanker (NB / ANL) applied to complex baseband samples before IF filtering.
 * Detects short impulses that stand well above the recent running envelope and attenuates them for a
 * short blanking window. Includes a duty-cycle guard so strong continuous carriers are not muted outright
 * (they are instead punched with occasional holes, mirroring real NB behaviour on overload).
 */
public final class NoiseBlanker {
    private static final int WINDOW = 1600;           // 100 ms at 16 kHz
    private static final int BLANK_SAMPLES = 40;      // 2.5 ms blanking burst
    private static final double DUTY_LIMIT = 0.35;    // max fraction of samples blanked in a 100 ms window
    private static final double RATIO = 4.2;          // spike must exceed running envelope by ~12.5 dB

    private double env = 0.01;
    private int blankLeft;
    private int windowCount;
    private int windowBlanked;
    private double lastGain = 1.0;

    public void reset() {
        env = 0.01;
        blankLeft = 0;
        windowCount = windowBlanked = 0;
        lastGain = 1.0;
    }

    public double lastGain() { return lastGain; }

    /** Modest SNR benefit against impulsive storm/static noise on the server side (0 dB in quiet conditions). */
    public static double serverBonusDb(double stormStrength, boolean enabled) {
        if (!enabled || stormStrength <= 0) return 0;
        return Math.min(4.5, Math.clamp(stormStrength, 0.0, 1.0) * 7.0);
    }

    /** Processes N complex samples in place. Returns number of samples attenuated in this call. */
    public int apply(double[] i, double[] q) {
        int hit = 0;
        for (int n = 0; n < i.length; n++) {
            double mag = Math.hypot(i[n], q[n]);
            if (blankLeft <= 0 && env > 1e-4 && mag > env * RATIO && mag > 0.015
                    && (windowBlanked + BLANK_SAMPLES) <= DUTY_LIMIT * WINDOW) {
                blankLeft = BLANK_SAMPLES;
            }
            double g = 1.0;
            if (blankLeft > 0) { g = 0.04; blankLeft--; hit++; windowBlanked++; }
            lastGain = g;
            i[n] *= g;
            q[n] *= g;
            // Track background envelope only from non-blanked samples.
            if (g == 1.0) env = 0.985 * env + 0.015 * Math.min(mag, env * 4.0 + 1e-6);

            if (++windowCount >= WINDOW) { windowCount = 0; windowBlanked = 0; }
        }
        return hit;
    }
}
