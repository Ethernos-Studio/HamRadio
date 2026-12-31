package radio.audio;

import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.locks.LockSupport;
import radio.Packets;
import radio.RadioCatalog.Mode;

/**
 * Standalone spectrum tap decoupled from the sound-card playback thread.
 *
 * <p>Feeds on received packets and local transmit samples directly. Own transmit no longer clears the
 * spectrum, and closed squelch / silent channels keep producing receiver noise floor so the waterfall
 * never stalls or falls back to synthetic peaks. Pure logic (Core) is unit-testable without threads.
 */
public final class SpectrumTap {
    private record Input(long source, float offset, byte[] pcm, boolean tx) {}

    private static final class Ring {
        final float[] buf = new float[8192];
        int head, size;
        void add(float v) {
            if (size == buf.length) { head = (head + 1) & (buf.length - 1); size--; }
            buf[(head + size) & (buf.length - 1)] = v;
            size++;
        }
        float take() {
            if (size == 0) return 0;
            float v = buf[head]; head = (head + 1) & (buf.length - 1); size--;
            return v;
        }
        void clear() { head = size = 0; }
    }

    private static final class Source {
        final Ring ring = new Ring();
        final ComplexMixer mixer = new ComplexMixer();
        float offset;
        long lastActive;
    }

    /** Synchronous sample-to-FFT engine; each tick advances one 20 ms (320 sample) frame. */
    public static final class Core {
        private BasebandSpectrum analyzer = new BasebandSpectrum();
        private final Map<Long, Source> sources = new HashMap<>();
        private final Source tx = new Source();
        private final SplittableRandom rnd = new SplittableRandom(0x5EEDBEEFL);
        private double fskPhase;

        public void pushRx(long sourceId, float offset, byte[] pcm) {
            if (pcm == null || pcm.length != Packets.FRAME) return;
            var s = sources.computeIfAbsent(sourceId, k -> new Source());
            s.offset = offset;
            for (int n = 0; n < pcm.length; n++) s.ring.add(Packets.decode(pcm[n]) / 32768.0f);
        }

        public void pushTx(byte[] pcm) {
            if (pcm == null || pcm.length != Packets.FRAME) return;
            for (int n = 0; n < pcm.length; n++) tx.ring.add(Packets.decode(pcm[n]) / 32768.0f);
        }

        public void reset() {
            analyzer = new BasebandSpectrum();
            sources.clear();
            tx.ring.clear();
        }

        public BasebandSpectrum.Frame tick(long now, long centerHz, double noiseDbm, boolean synthTx, Mode synthMode, boolean synthKeyDown) {
            double[] i = new double[Packets.FRAME], q = new double[Packets.FRAME];
            double noiseSigma = Math.clamp(0.0035 * Math.pow(10, Math.clamp(noiseDbm + 130, -25, 25) / 45.0), 0.0012, 0.012);

            for (var it = sources.entrySet().iterator(); it.hasNext(); ) {
                var s = it.next().getValue();
                if (s.ring.size > 0) s.lastActive = now;
                else if (now - s.lastActive > 700_000_000L) { it.remove(); continue; }
                for (int n = 0; n < Packets.FRAME; n++) s.mixer.add(s.ring.take(), 0.55, s.offset, i, q, n);
            }
            for (int n = 0; n < Packets.FRAME; n++) tx.mixer.add(tx.ring.take() * 1.5, 0.85, 0, i, q, n);

            if (synthTx) synthFor(synthMode, now, synthKeyDown, i, q);

            for (int n = 0; n < Packets.FRAME; n++) {
                i[n] += rnd.nextGaussian() * noiseSigma;
                q[n] += rnd.nextGaussian() * noiseSigma;
            }
            return analyzer.accept(i, q, centerHz, now);
        }

        private void synthFor(Mode mode, long now, boolean keyDown, double[] i, double[] q) {
            Mode m = mode == null ? Mode.FT8 : mode;
            if (m == Mode.FT8) {
                // FT8 8-FSK: 6.25 Hz tone spacing with a new symbol every 160 ms.
                long symbolIndex = Math.floorDiv(now, 160_000_000L);
                int sym = Math.floorMod((int) ((symbolIndex * 0x9E3779B97F4A7C15L) >>> 32), 8);
                double freq = 1300 + sym * 6.25;
                for (int n = 0; n < Packets.FRAME; n++) {
                    fskPhase += Math.TAU * freq / ComplexMixer.RATE;
                    i[n] += 0.42 * Math.sin(fskPhase);
                    q[n] += 0.42 * Math.cos(fskPhase);
                }
            } else if (m == Mode.APRS) {
                double freq = (Math.floorDiv(now, 1_700_000L) & 1) == 0 ? 1200 : 2200;
                for (int n = 0; n < Packets.FRAME; n++) {
                    fskPhase += Math.TAU * freq / ComplexMixer.RATE;
                    i[n] += 0.35 * Math.sin(fskPhase);
                    q[n] += 0.35 * Math.cos(fskPhase);
                }
            } else if (m == Mode.CW && keyDown) {
                for (int n = 0; n < Packets.FRAME; n++) {
                    fskPhase += Math.TAU * 700 / ComplexMixer.RATE;
                    i[n] += 0.4 * Math.sin(fskPhase);
                }
            }
        }
    }

    private final ArrayBlockingQueue<Input> queue = new ArrayBlockingQueue<>(192);
    private volatile BasebandSpectrum.Frame frame;
    private volatile boolean active;
    private volatile long centerHz;
    private volatile double noiseDbm = -130;
    private volatile boolean synthTx, synthKeyDown;
    private volatile Mode synthMode = Mode.FT8;
    private Thread worker;

    public synchronized void setActive(boolean on, long hz, double noise) {
        centerHz = hz; noiseDbm = noise;
        if (on) {
            active = true;
            if (worker == null || !worker.isAlive()) {
                worker = Thread.ofPlatform().daemon().name("hamradio-spectrum-tap").start(this::run);
            }
        } else {
            active = false;
            frame = null;
            queue.clear();
        }
    }

    public void pushRx(long source, float offset, byte[] pcm) { offer(new Input(source, offset, pcm, false)); }
    public void pushTx(byte[] pcm) { offer(new Input(0, 0, pcm, true)); }
    public void setSynth(boolean txActive, Mode mode, boolean keyDown) { synthTx = txActive; synthMode = mode; synthKeyDown = keyDown; }
    public BasebandSpectrum.Frame frame() { return frame; }

    private void offer(Input in) { if (!active || in.pcm() == null) return; if (!queue.offer(in)) { queue.poll(); queue.offer(in); } }

    private void run() {
        var engine = new Core();
        while (active) {
            long start = System.nanoTime();
            Input in;
            int budget = 0;
            while ((in = queue.poll()) != null && budget++ < 64) {
                if (in.tx()) engine.pushTx(in.pcm()); else engine.pushRx(in.source(), in.offset(), in.pcm());
            }
            var next = engine.tick(start, centerHz, noiseDbm, synthTx, synthMode, synthKeyDown);
            if (next != null) frame = next;
            long remain = 20_000_000L - (System.nanoTime() - start);
            if (remain > 0) LockSupport.parkNanos(Math.min(remain, 20_000_000L));
        }
        frame = null;
    }
}
