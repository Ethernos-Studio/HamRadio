package radio;

/** Pure helper calculations for the EME operator aids (linear polarization advice and echo timing windows). */
public final class EmeHelpers {
    private EmeHelpers() {}

    public record PolarAdvice(int preferredMode, double lossVdb, double lossHdb, double faradayDeg) {
        public String summary() {
            String best = preferredMode == 0 ? "V" : "H";
            return String.format(java.util.Locale.ROOT, "法拉第旋转估算 %+.0f°  线极化参考损耗 V %.1f / H %.1f dB（参考建议 %s）",
                faradayDeg, lossVdb, lossHdb, best);
        }
    }

    /** Linear polarization loss reference given round-trip Faraday rotation from vertical (degrees). */
    public static PolarAdvice polarAdvice(double faradayDeg) {
        double rad = Math.toRadians(faradayDeg);
        double c = Math.cos(rad), s = Math.sin(rad);
        double lossV = Math.min(25.0, -10.0 * Math.log10(Math.max(Math.pow(10, -2.5), c * c)));
        double lossH = Math.min(25.0, -10.0 * Math.log10(Math.max(Math.pow(10, -2.5), s * s)));
        return new PolarAdvice(lossV <= lossH ? 0 : 1, lossV, lossH, faradayDeg);
    }

    /** Tracks local keying edges to show when delayed moon-bounce echoes are expected back. */
    public static final class EchoTracker {
        private long txStartMs = Long.MIN_VALUE, lastTxEndMs = Long.MIN_VALUE;
        private boolean wasKeyed;

        public void reset() { txStartMs = lastTxEndMs = Long.MIN_VALUE; wasKeyed = false; }

        public record Status(String text, double progress, boolean windowOpen) {}

        public Status update(long nowMs, boolean keyed, double delaySec) {
            double delayMs = Math.clamp(delaySec, 0.5, 10.0) * 1000.0;
            if (keyed && !wasKeyed) { txStartMs = nowMs; lastTxEndMs = nowMs; }
            if (!keyed && wasKeyed) lastTxEndMs = nowMs;
            wasKeyed = keyed;

            if (keyed) {
                if (txStartMs == Long.MIN_VALUE) txStartMs = nowMs;
                long startEcho = (long) (txStartMs + delayMs);
                if (nowMs >= startEcho) return new Status("月面回声已到达：按住发射期间持续返回回波", 1.0, true);
                double frac = Math.clamp((nowMs - txStartMs) / delayMs, 0.0, 1.0);
                return new Status(String.format(java.util.Locale.ROOT, "发射中：约 %.1f 秒后开始收到回波（按住讲话时回声会叠在后面）", (startEcho - nowMs) / 1000.0), frac, false);
            }
            if (lastTxEndMs == Long.MIN_VALUE) return new Status("发射一段 CW 或语音，约 2.56 秒后可在此观察回声返回窗口", 0.0, false);

            long winStart = (long) (txStartMs + delayMs), winEnd = (long) (lastTxEndMs + delayMs);
            if (nowMs >= winStart && nowMs <= winEnd) {
                double frac = winEnd > winStart ? Math.clamp((nowMs - winStart) / (double) (winEnd - winStart), 0.0, 1.0) : 1.0;
                return new Status(String.format(java.util.Locale.ROOT, "回声窗口开启中：预计还能听到约 %.1f 秒自回声", Math.max(0.0, (winEnd - nowMs) / 1000.0)), frac, true);
            }
            if (nowMs < winStart) {
                double frac = Math.clamp(1.0 - (winStart - nowMs) / delayMs, 0.0, 1.0);
                return new Status(String.format(java.util.Locale.ROOT, "松键完毕：预计 %.1f 秒后进入回声窗口", (winStart - nowMs) / 1000.0), frac, false);
            }
            return new Status("本次回声窗口已结束，可再次短发射观察下一段回声", 0.0, false);
        }
    }
}
