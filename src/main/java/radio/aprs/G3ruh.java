package radio.aprs;

import java.util.Arrays;
import java.util.SplittableRandom;

/**
 * 9600 baud G3RUH 调制解调。
 *
 * <p>现实里 9600 的分组不是把 1200 的 AFSK 调快，而是把数据直接做 NRZI 差分、
 * 再过 x^17 + x^12 + 1 的自同步加扰，用基带直接调频。加扰器让数据看起来是随机流，
 * 接收端靠同一多项式自恢复，不需要额外同步字；代价是任何一位错都会在解扰时
 * 扩散成 17 位，所以这一档必须靠 FCS 兜底。
 *
 * <p>这里做到符号级：加扰、NRZI、按 9600 符号率生成基带、接收端积分判决、
 * 解扰，再交给 {@link Ax25} 做 HDLC 与 FCS 校验。采样率沿用链路里 48 kHz。
 */
public final class G3ruh {
    public static final int BAUD = 9600;
    public static final int RATE = 48000;
    /** 每个符号的采样数，正好 5。 */
    public static final int SPB = RATE / BAUD;

    private G3ruh() {}

    /** 自同步加扰，多项式 x^17 + x^12 + 1，初值全 1。 */
    public static boolean[] scramble(boolean[] bits) {
        boolean[] out = new boolean[bits.length];
        int state = 0x1ffff;
        for (int i = 0; i < bits.length; i++) {
            boolean fb = ((state >> 16) & 1) != 0 ^ ((state >> 11) & 1) != 0;
            out[i] = bits[i] ^ fb;
            state = ((state << 1) & 0x1ffff) | (out[i] ? 1 : 0);
        }
        return out;
    }

    public static boolean[] descramble(boolean[] bits) {
        boolean[] out = new boolean[bits.length];
        int state = 0x1ffff;
        for (int i = 0; i < bits.length; i++) {
            boolean fb = ((state >> 16) & 1) != 0 ^ ((state >> 11) & 1) != 0;
            out[i] = bits[i] ^ fb;
            state = ((state << 1) & 0x1ffff) | (bits[i] ? 1 : 0);
        }
        return out;
    }

    /** NRZI 差分编码：1 不跳变、0 跳变，与 AFSK 那一路的约定一致。 */
    public static boolean[] nrzi(boolean[] bits) {
        boolean[] out = new boolean[bits.length];
        boolean tone = true;
        for (int i = 0; i < bits.length; i++) {
            if (!bits[i]) tone = !tone;
            out[i] = tone;
        }
        return out;
    }

    public static boolean[] denrzi(boolean[] symbols) {
        boolean[] out = new boolean[symbols.length];
        boolean prev = symbols.length > 0 && symbols[0];
        for (int i = 1; i < symbols.length; i++) {
            out[i] = symbols[i] == prev;
            prev = symbols[i];
        }
        if (symbols.length > 0) out[0] = true;
        return out;
    }

    /** 基带：每个符号 5 个采样，直流 ±1，加一点点高斯噪声。 */
    public static short[] modulate(boolean[] hdlcBits, double snrDb, long seed) {
        var scrambled = nrzi(scramble(hdlcBits));
        short[] pcm = new short[scrambled.length * SPB];
        var rnd = new SplittableRandom(seed);
        double sigma = Math.pow(10, -snrDb / 20);
        for (int b = 0; b < scrambled.length; b++) {
            double level = scrambled[b] ? 1 : -1;
            for (int n = 0; n < SPB; n++) {
                double v = level + rnd.nextGaussian() * sigma;
                pcm[b * SPB + n] = (short) Math.clamp(Math.round(v * 12000), -32768, 32767);
            }
        }
        return pcm;
    }

    /**
     * 接收：每 5 个采样积分一次判决，再解 NRZI 与解扰。返回的还是比特流，
     * 是否成帧交给 {@link Ax25#decode(boolean[])}。
     */
    public static boolean[] demodulate(short[] pcm) {
        int symbols = pcm.length / SPB;
        boolean[] raw = new boolean[symbols];
        for (int b = 0; b < symbols; b++) {
            int sum = 0;
            for (int n = 0; n < SPB; n++) sum += pcm[b * SPB + n];
            raw[b] = sum >= 0;
        }
        return descramble(denrzi(raw));
    }

    /** 整条链：字节 → 帧 → 加扰 → 基带 → 判决 → HDLC。失败返回 null。 */
    public static Ax25.Frame loopback(Ax25.Frame frame, double snrDb, long seed) {
        boolean[] hdlc = Ax25.encode(frame);
        short[] pcm = modulate(hdlc, snrDb, seed);
        boolean[] back = demodulate(pcm);
        return Ax25.decode(back);
    }

    static boolean[] slice(boolean[] a, int from, int to) {
        return Arrays.copyOfRange(a, from, Math.min(a.length, to));
    }
}
