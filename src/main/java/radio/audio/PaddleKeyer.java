package radio.audio;

/**
 * Automatic CW paddle keyer (pure JVM, deterministic nanosecond schedule).
 * Modes: 0 straight key (caller drives key state directly), 1 single-lever paddle,
 * 2 iambic mode A, 3 iambic mode B.
 * Element timing uses the PARIS unit: 1u = 1200/WPM ms (dit 1u, dah 3u, intra-element gap 1u).
 */
public final class PaddleKeyer {
    public static final int STRAIGHT = 0, SINGLE_PADDLE = 1, IAMBIC_A = 2, IAMBIC_B = 3;

    public int mode = STRAIGHT;
    public int wpm = 20;

    private boolean sounding;
    private boolean soundIsDah;
    private long soundEndNs;
    private long spaceUntilNs;
    private boolean pendingDit, pendingDah; // paddle squeezes detected during the current sounding element
    private boolean prevDit, prevDah;
    private boolean lastAutoWasDah = true;

    public PaddleKeyer() {}

    public PaddleKeyer(int mode, int wpm) {
        this.mode = mode;
        this.wpm = Math.clamp(wpm, 5, 40);
    }

    public long unitNs() { return Morse.unitNanos(Math.clamp(wpm, 5, 40)); }

    public void reset() {
        sounding = false;
        soundIsDah = false;
        soundEndNs = 0;
        spaceUntilNs = 0;
        pendingDit = pendingDah = false;
        prevDit = prevDah = false;
        lastAutoWasDah = true;
    }

    public boolean isSounding() { return sounding; }

    /**
     * Advances to sample time nowNs with current dit/dah paddle lever positions.
     * Returns true when the key output is down during this sample. Call once per audio sample.
     */
    public boolean next(long nowNs, boolean dit, boolean dah) {
        if (mode == STRAIGHT) return dit || dah;
        long unit = unitNs();

        // Record new paddle squeezes that happen while an element is currently sounding (for Iambic B memory).
        boolean ditRise = dit && !prevDit, dahRise = dah && !prevDah;
        if (sounding) {
            if (ditRise) pendingDit = true;
            if (dahRise) pendingDah = true;
            if (nowNs < soundEndNs) { prevDit = dit; prevDah = dah; return true; }
            // Current element finished at soundEndNs; schedule 1u intra-element space from its exact end.
            sounding = false;
            spaceUntilNs = soundEndNs + unit;
        }
        prevDit = dit;
        prevDah = dah;

        if (nowNs < spaceUntilNs) return false;

        boolean nextIsDah = false;
        boolean start = false;
        if (mode == SINGLE_PADDLE) {
            if (dit) { nextIsDah = false; start = true; }
            else if (dah) { nextIsDah = true; start = true; }
        } else {
            // Iambic modes: accumulated squeeze during the previous element (Iambic B only) comes first.
            if (mode == IAMBIC_B && pendingDah) { nextIsDah = true; start = true; pendingDah = false; pendingDit = false; }
            else if (mode == IAMBIC_B && pendingDit) { nextIsDah = false; start = true; pendingDit = false; pendingDah = false; }
            else {
                pendingDit = pendingDah = false;
                if (dit && dah) { nextIsDah = !lastAutoWasDah; start = true; }
                else if (dit) { nextIsDah = false; start = true; }
                else if (dah) { nextIsDah = true; start = true; }
            }
        }
        if (!start) return false;

        long startAt = spaceUntilNs > 0 ? spaceUntilNs : nowNs;
        if (nowNs - startAt > unit / 4) { startAt = nowNs; pendingDit = pendingDah = false; }
        long dur = nextIsDah ? 3 * unit : unit;
        soundIsDah = nextIsDah;
        lastAutoWasDah = nextIsDah;
        sounding = true;
        soundEndNs = startAt + dur;
        spaceUntilNs = startAt + dur + unit;
        return nowNs < soundEndNs;
    }

    /** Used by self-tests to inspect schedule anchor. */
    long soundEndForTest() { return soundEndNs; }
}
