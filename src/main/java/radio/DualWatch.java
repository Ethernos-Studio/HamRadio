package radio;

/**
 * Dual-watch receive/transmit state machine (pure JVM).
 * Four modes: 0 main-only RX/TX, 1 DWR (alternate RX while idle, respond on active RX channel),
 * 2 cross-band (fixed RX on secondary VFO, TX on main VFO), 3 DW (alternate RX while idle, TX on main VFO).
 * Idle alternation runs every 100 ms; formal receive freezes the countdown, and a 3.6 s listen window
 * follows RX end or TX end before 100 ms alternation resumes. Unconfirmed squelch blips hold for 1.0 s.
 */
public final class DualWatch {
    public static final int MAIN_ONLY = 0, DUAL_RESPOND = 1, CROSS_BAND = 2, MAIN_TX_DUAL_RX = 3;

    public static final long TOGGLE_MS = 100;
    public static final long AFTER_RX_BLIP_MS = 1000;
    public static final long AFTER_RX_MS = 3600;
    public static final long AFTER_TX_MS = 3600;
    /** Voice packets arrive every 20 ms; if no valid packet arrives for this long, formal RX is considered ended. */
    private static final long RX_GAP_END_MS = 120;
    private long maxGapMs = RX_GAP_END_MS;

    private boolean listenB;
    private boolean rxVfoActive;
    private boolean alternating = true;
    private long remainMs = TOGGLE_MS;
    private long lastTickMs = Long.MIN_VALUE;
    long lastTouchMs;
    private long lastRxPacketMs = Long.MIN_VALUE;
    private boolean formalRx;
    private boolean lastActiveB, hasLastActive;

    public static boolean validMode(int m) { return m >= 0 && m <= 3; }

    public static String shortLabel(int mode) {
        return switch (mode) {
            case DUAL_RESPOND -> "DWR 双频响应";
            case CROSS_BAND -> "XB 主发副收";
            case MAIN_TX_DUAL_RX -> "DW 主发双收";
            default -> "主信道收发";
        };
    }

    /** Current listening slot: 0 = VFO A (hz), 1 = VFO B (second). */
    public int listenSlot(int mode, boolean mainB) {
        if (mode == MAIN_ONLY) return mainB ? 1 : 0;
        if (mode == CROSS_BAND) return mainB ? 0 : 1;
        return listenB ? 1 : 0;
    }

    /** Advances timers. Call regularly (e.g. once per server tick) with monotonic time in milliseconds. */
    public void tick(long nowMs, int mode, boolean mainB, boolean transmitting) {
        long dt = lastTickMs == Long.MIN_VALUE ? 50 : Math.clamp(nowMs - lastTickMs, 0L, 1000L);
        lastTickMs = nowMs;
        lastTouchMs = nowMs;

        if (mode == MAIN_ONLY) {
            listenB = mainB;
            rxVfoActive = true;
            alternating = false;
            formalRx = false;
            remainMs = AFTER_RX_MS;
            return;
        }
        if (mode == CROSS_BAND) {
            listenB = !mainB;
            rxVfoActive = false;
            alternating = false;
            formalRx = false;
            return;
        }
        if (transmitting) {
            formalRx = false;
            maxGapMs = RX_GAP_END_MS;
            alternating = false;
            remainMs = AFTER_TX_MS;
            return;
        }
        if (formalRx) {
            if (nowMs - lastRxPacketMs <= Math.max(RX_GAP_END_MS, maxGapMs)) {
                remainMs = AFTER_RX_MS;
                return; // countdown frozen while receiving
            }
            formalRx = false; // station stopped talking; remaining 3.6 s hold window starts counting down now
            maxGapMs = RX_GAP_END_MS; // do not leak CW's 900 ms carrier-gap tolerance into later voice/squelch sessions
        }
        remainMs -= dt;
        if (remainMs <= 0) {
            alternate();
        }
    }

    private void alternate() {
        listenB = !listenB;
        alternating = true;
        rxVfoActive = false;
        remainMs = TOGGLE_MS;
        formalRx = false;
    }

    /**
     * Reports squelch activity heard on the CURRENT listen slot during route().
     * effective = true when the signal passes demodulation SNR/squelch requirements (enters formal RECEIVE).
     */
    public void noteSignal(long nowMs, int mode, boolean effective) {
        noteSignal(nowMs, mode, effective, RX_GAP_END_MS);
    }

    /** Variant allowing a longer carrier-gap tolerance for CW (bridges dit/dah and inter-character silences). */
    public void noteSignal(long nowMs, int mode, boolean effective, long gapEndMs) {
        if (mode == MAIN_ONLY || mode == CROSS_BAND) return;
        lastTickMs = nowMs;
        lastTouchMs = nowMs;
        if (effective) {
            maxGapMs = Math.max(RX_GAP_END_MS, gapEndMs);
            formalRx = true;
            alternating = false;
            remainMs = AFTER_RX_MS;
            lastRxPacketMs = nowMs;
            lastActiveB = listenB;
            hasLastActive = true;
            if (mode == DUAL_RESPOND) rxVfoActive = true;
        } else if (!formalRx) {
            // Initial squelch blip before signal confirmation: 1.0 s listen window.
            alternating = false;
            remainMs = AFTER_RX_BLIP_MS;
        }
    }

    /** PTT pressed: decides which slot to transmit on and locks the post-TX hold window. Returns slot 0 or 1. */
    public int beginTx(int mode, boolean mainB, long nowMs) {
        lastTickMs = nowMs;
        lastTouchMs = nowMs;
        int mainSlot = mainB ? 1 : 0;
        int txSlot = mainSlot;
        if (mode == MAIN_ONLY) {
            listenB = mainB;
            txSlot = mainSlot;
        } else if (mode == CROSS_BAND) {
            // XB keeps RX on the secondary VFO even while transmitting on main TX VFO.
            listenB = !mainB;
            txSlot = mainSlot;
            lastActiveB = mainB;
            hasLastActive = true;
            return txSlot;
        } else if (mode == DUAL_RESPOND) {
            if (rxVfoActive) txSlot = listenB ? 1 : 0;
            else { txSlot = mainSlot; listenB = mainB; }
            rxVfoActive = true;
        } else {
            // MAIN_TX_DUAL_RX: always TX on main, and RX_VFO is pulled back to main for the hold window.
            txSlot = mainSlot;
            listenB = mainB;
            rxVfoActive = true;
        }
        remainMs = AFTER_TX_MS;
        alternating = false;
        formalRx = false;
        lastActiveB = txSlot == 1;
        hasLastActive = true;
        return txSlot;
    }

    /** PTT released: restart the 3.6 s post-transmit hold on the channel just used. */
    public void endTx(int mode, long nowMs) {
        lastTickMs = nowMs;
        lastTouchMs = nowMs;
        if (mode == MAIN_ONLY || mode == CROSS_BAND) return;
        remainMs = AFTER_TX_MS;
        alternating = false;
        formalRx = false;
    }

    /** Immediately snap listen phase to a newly selected mode. */
    public void resetPhase(int mode, boolean mainB, long nowMs) {
        lastTouchMs = nowMs;
        lastTickMs = nowMs;
        formalRx = false;
        lastRxPacketMs = Long.MIN_VALUE;
        maxGapMs = RX_GAP_END_MS;
        rxVfoActive = mode == MAIN_ONLY;
        if (mode == MAIN_ONLY) { listenB = mainB; alternating = false; }
        else if (mode == CROSS_BAND) { listenB = !mainB; alternating = false; }
        else { listenB = mainB; alternating = true; }
        remainMs = TOGGLE_MS;
    }

    void listenBForTest(boolean b) { this.listenB = b; }
    public boolean isAlternating() { return alternating; }
    public boolean isLocked() { return !alternating; }
    public boolean isRxVfoActive() { return rxVfoActive; }
    public boolean inFormalRx() { return formalRx; }
    public boolean lastActiveB() { return lastActiveB; }
    public boolean hasLastActive() { return hasLastActive; }
    public long remainMs() { return Math.max(0, remainMs); }
}
