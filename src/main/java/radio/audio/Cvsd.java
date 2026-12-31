package radio.audio;

/**
 * CVSD 话音编解码：连续可变斜率增量调制，无专利。
 *
 * <p>每采样只发 1 位，靠「最近 3 位相同就放大步长、否则收紧」做音节压扩，
 * 这是军用与航空电台里最常见的 16 kbit/s 话音编码。相对 AMBE 这类带专利的
 * 声码器，CVSD 简单、可审计、不需要码本，适合当作模组里的载波话音档。
 */
public final class Cvsd {
    public static final int RATE = 8000;
    /** 步长上下限与适配系数，取经典 16 kbit/s 参数。 */
    private static final int STEP_MIN = 16, STEP_MAX = 3200;
    private static final double DECAY = 0.95, BOOST = 1.6, INIT = 200;

    private Cvsd() {}

    public static boolean[] encode(short[] pcm) {
        boolean[] bits = new boolean[pcm.length];
        double acc = 0, step = INIT;
        int last = 0;
        for (int i = 0; i < pcm.length; i++) {
            boolean bit = pcm[i] >= acc;
            bits[i] = bit;
            acc += bit ? step : -step;
            acc = Math.clamp(acc, -32768, 32767);
            boolean same = (last & 7) == 7 || (last & 7) == 0;
            step = same ? Math.min(STEP_MAX, step * BOOST) : Math.max(STEP_MIN, step * DECAY + STEP_MIN * 0.5);
            last = ((last << 1) | (bit ? 1 : 0)) & 7;
        }
        return bits;
    }

    public static short[] decode(boolean[] bits) {
        short[] pcm = new short[bits.length];
        double acc = 0, step = INIT;
        int last = 0;
        for (int i = 0; i < bits.length; i++) {
            acc += bits[i] ? step : -step;
            acc = Math.clamp(acc, -32768, 32767);
            pcm[i] = (short) Math.round(acc);
            boolean same = (last & 7) == 7 || (last & 7) == 0;
            step = same ? Math.min(STEP_MAX, step * BOOST) : Math.max(STEP_MIN, step * DECAY + STEP_MIN * 0.5);
            last = ((last << 1) | (bits[i] ? 1 : 0)) & 7;
        }
        return pcm;
    }

    /** 16 kbit/s 占用带宽的名义值，链路预算里按这个算。 */
    public static int bitrate() { return RATE; }
}
