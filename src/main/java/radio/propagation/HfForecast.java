package radio.propagation;

import radio.RadioCatalog;
import radio.SpaceWeather;

import java.util.ArrayList;
import java.util.List;

/** Turns the ionospheric column into the numbers an operator reads: MUF, LUF and per-band outlook. */
public final class HfForecast {
    public static final double CONTROL_METRES = 3_000_000;

    public record Band(String name, long hz, String state, double marginDb) {}

    public record Report(double sfi, double kp, String source, long fetchedAt, double muf, double luf,
                         double foF2, double absorption, double sunlight, String note, List<Band> bands) {}

    public static Report of(SpaceWeather.Conditions c, List<RadioCatalog.Band> bands, long now) {
        LiveSpaceWeather.Feed feed = LiveSpaceWeather.feed();
        double solar = feed.live(now) ? feed.solarFactor() : 1.0;
        double layer = Math.max(180_000, c.height());
        double oblique = Math.hypot(CONTROL_METRES, 2 * layer) / (2 * layer);
        double base = c.sunlight() > 0.02 ? 7.3 : 3.1;
        double muf = Math.min(36, base * oblique * solar);
        double luf = (c.sunlight() > 0.02 ? 4.2 : 1.7) * Math.sqrt(oblique);
        double absorption = c.absorption() * (feed.live(now) ? feed.absorptionFactor() : 1.0);

        List<Band> out = new ArrayList<>();
        for (RadioCatalog.Band b : bands) {
            long hz = b.home();
            double mhz = hz / 1e6;
            String state;
            double margin;
            if (mhz > 30) {
                boolean vhf = mhz >= 50;
                state = c.sporadicE() > 0.35 && vhf ? "偶发 E" : mhz <= 54 ? "视距" : "视距/中继";
                margin = c.sporadicE() > 0.35 && vhf ? 6 : 0;
            } else if (mhz > muf) {
                state = mhz > muf * 1.25 ? "关闭" : "边缘";
                margin = -20 * Math.log10(Math.max(1e-3, mhz / Math.max(1e-3, muf)));
            } else if (mhz < luf) {
                state = "吸收过高";
                margin = 20 * Math.log10(Math.max(1e-3, luf) / Math.max(1e-3, mhz)) * -1;
            } else {
                margin = 20 * Math.log10(Math.max(1e-3, muf) / Math.max(1e-3, mhz));
                state = margin >= 3 ? "稳定" : "可用";
            }
            out.add(new Band(b.name(), hz, state, round(margin, 1)));
        }
        String note = feed.live(now) ? "频率数据来自 NOAA SWPC，模型按现场电离层换算" : "离线模型（未取到现实数据，或已关闭联网）";
        return new Report(round(feed.sfi(), 0), round(feed.kp(), 0), feed.live(now) ? feed.source() : "model",
                feed.fetchedAt(), round(muf, 2), round(luf, 2), round(c.criticalMHz(), 2), round(absorption, 1),
                round(c.sunlight(), 2), note, List.copyOf(out));
    }

    private static double round(double v, int digits) {
        double s = Math.pow(10, digits);
        return Math.round(v * s) / s;
    }

    private HfForecast() {}
}
