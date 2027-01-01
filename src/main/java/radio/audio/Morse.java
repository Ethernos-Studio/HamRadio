package radio.audio;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * International Morse timing compiler (PARIS dot length = 1200 / WPM ms).
 * Produces absolute key down/up timestamps relative to playback start so the CW keyer can synthesize
 * smooth envelopes with sub-sample timing precision, independent of game tick quantisation.
 */
public final class Morse {
    private static final Map<Character, String> CODES = new HashMap<>();
    static {
        String[][] entries = {
            {"A", ".-"}, {"B", "-..."}, {"C", "-.-."}, {"D", "-.."}, {"E", "."}, {"F", "..-."},
            {"G", "--."}, {"H", "...."}, {"I", ".."}, {"J", ".---"}, {"K", "-.-"}, {"L", ".-.."},
            {"M", "--"}, {"N", "-."}, {"O", "---"}, {"P", ".--."}, {"Q", "--.-"}, {"R", ".-."},
            {"S", "..."}, {"T", "-"}, {"U", "..-"}, {"V", "...-"}, {"W", ".--"}, {"X", "-..-"},
            {"Y", "-.--"}, {"Z", "--.."},
            {"0", "-----"}, {"1", ".----"}, {"2", "..---"}, {"3", "...--"}, {"4", "....-"},
            {"5", "....."}, {"6", "-...."}, {"7", "--..."}, {"8", "---.."}, {"9", "----."},
            {".", ".-.-.-"}, {",", "--..--"}, {"?", "..--.."}, {"/", "-..-."}, {"=", "-...-"},
            {"+", ".-.-."}, {"-", "-....-"}, {":", "---..."}, {"(", "-.--."}, {")", "-.--.-"},
            {"'", ".----."}, {"!", "-.-.--"}, {"&", ".-..."}, {";", "-.-.-."}, {"@", ".--.-."},
            {"\"", ".-..-."}
        };
        for (var e : entries) CODES.put(e[0].charAt(0), e[1]);
    }

    public static final class Schedule {
        public final long[] times;
        public final boolean[] levels;
        public final long durationNanos;
        public final int ignoredChars;

        Schedule(long[] times, boolean[] levels, long durationNanos, int ignoredChars) {
            this.times = times; this.levels = levels; this.durationNanos = durationNanos; this.ignoredChars = ignoredChars;
        }

        public boolean isEmpty() { return times.length == 0; }
    }

    public static long unitNanos(int wpm) { return Math.round(1_200_000_000.0 / Math.clamp(wpm, 5, 40)); }

    /**
     * Compiles text to key down/up transitions: dit 1u, dah 3u, intra-character gap 1u, inter-character gap 3u,
     * word gap 7u, plus a 200 ms lead-in. Unsupported characters (e.g. CJK) are skipped and counted in ignoredChars.
     */
    public static Schedule schedule(String text, int wpm) {
        if (text == null || text.isBlank()) return new Schedule(new long[0], new boolean[0], 0, 0);
        String upper = text.toUpperCase(Locale.ROOT);
        long unit = unitNanos(wpm);
        long[] times = new long[upper.length() * 2 + 8];
        boolean[] levels = new boolean[times.length];
        int n = 0;
        long t = 200_000_000L; // 200 ms lead-in silence
        boolean anySymbolYet = false, lastWasSpace = false;
        int ignored = 0;

        for (int i = 0; i < upper.length(); i++) {
            char ch = upper.charAt(i);
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') {
                if (anySymbolYet) lastWasSpace = true;
                continue;
            }
            String code = CODES.get(ch);
            if (code == null) { ignored++; continue; }
            for (int k = 0; k < code.length(); k++) {
                long gapUnits = k > 0 ? 1 : (!anySymbolYet ? 0 : (lastWasSpace ? 7 : 3));
                long start = t + gapUnits * unit;
                long end = start + (code.charAt(k) == '-' ? 3 : 1) * unit;
                if (n + 2 >= times.length) {
                    long[] nt = new long[times.length * 2]; System.arraycopy(times, 0, nt, 0, n); times = nt;
                    boolean[] nl = new boolean[levels.length * 2]; System.arraycopy(levels, 0, nl, 0, n); levels = nl;
                }
                times[n] = start; levels[n] = true; n++;
                times[n] = end; levels[n] = false; n++;
                t = end;
                anySymbolYet = true;
            }
            lastWasSpace = false;
        }
        long[] ft = new long[n];
        boolean[] fl = new boolean[n];
        System.arraycopy(times, 0, ft, 0, n);
        System.arraycopy(levels, 0, fl, 0, n);
        long duration = (n == 0 ? 0 : ft[n - 1] + 250_000_000L);
        return new Schedule(ft, fl, duration, ignored);
    }

    private Morse() {}
}
