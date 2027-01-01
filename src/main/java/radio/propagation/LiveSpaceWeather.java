package radio.propagation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Optional live solar-terrestrial indices (NOAA SWPC). Any failure silently falls back to the game model. */
public final class LiveSpaceWeather {
    private static final Gson GSON = new GsonBuilder().create();
    private static final Pattern FLUX = Pattern.compile("Solar flux\\s+(\\d+)");
    private static final Pattern A_INDEX = Pattern.compile("planetary A-index\\s+(\\d+)");
    private static final Pattern K_INDEX = Pattern.compile("K-index[^.]*?was\\s+([0-9]+(?:\\.[0-9]+)?)");
    private static volatile Path dir;

    private static Path dir() {
        Path d = dir;
        if (d == null) {
            try { d = FabricLoader.getInstance().getConfigDir().resolve("hamradio"); }
            catch (Throwable t) { d = Path.of("config", "hamradio"); }
            dir = d;
        }
        return d;
    }

    private static Path cache() { return dir().resolve("space-weather.json"); }

    private static Path config() { return dir().resolve("live-weather.properties"); }

    public record Feed(long fetchedAt, double sfi, double aIndex, double kp, String source) {
        public static final Feed NONE = new Feed(0, 0, 0, 0, "model");

        public boolean live(long now) {
            // 系统时钟明显回拨到拉取时间之前时不沿用缓存，避免旧数据被无限当成有效数据
            return sfi > 0 && fetchedAt > 0 && now >= fetchedAt - 300 && now - fetchedAt < 6 * 3600;
        }

        /** foF2 scales roughly with the square root of the 10.7 cm flux; 150 sfu is the calibration point. */
        public double solarFactor() { return sfi <= 0 ? 1.0 : Math.clamp(Math.sqrt(sfi / 150.0), 0.62, 1.55); }

        /** Geomagnetic storms heat the D layer and raise absorption. */
        public double absorptionFactor() { return 1.0 + Math.max(0.0, kp - 3.0) * 0.14; }
    }

    private static volatile Feed feed = Feed.NONE;
    private static volatile String state = "未启用";

    public static Feed feed() { return feed; }

    public static String state() { return state; }

    /** Side-effect-free accessor; network polling is owned by logical server start/stop lifecycle. */
    public static Feed ensure() { return feed; }

    private static Thread worker;
    private static volatile boolean running;

    /** Start (or restart cleanly) live polling when a logical server (dedicated OR singleplayer integrated) starts. */
    public static synchronized void serverStarted() {
        stopWorker();
        feed = Feed.NONE;
        loadCache();
        running = true;
        Thread t = new Thread(LiveSpaceWeather::loop, "hamradio-live-weather");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    /** Stop polling and clear per-world feed state when a logical server stops (singleplayer world close or dedicated stop). */
    public static synchronized void serverStopping() {
        stopWorker();
        feed = Feed.NONE;
        state = "未启用";
    }

    private static void stopWorker() {
        running = false;
        Thread t = worker;
        worker = null;
        if (t != null) {
            t.interrupt();
            try { t.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    /** 解析刷新间隔秒数：非法或非正数回退 3600，最小 60 秒；绝不让坏配置把后台线程打死。 */
    public static long parseIntervalSeconds(String raw) {
        try {
            long v = Long.parseLong(String.valueOf(raw).trim());
            return v <= 0 ? 3600L : Math.max(60L, v);
        } catch (Exception e) {
            return 3600L;
        }
    }

    private static void loop() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
        long lastAttemptMs = 0;
        if (feed.fetchedAt() > 0) {
            long cacheMs = feed.fetchedAt() * 1000L;
            if (cacheMs <= System.currentTimeMillis() + 300_000L) lastAttemptMs = cacheMs;
        }
        long lastConfigLoad = Long.MIN_VALUE;
        Properties cfg = defaultProps();
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                long nowMs = System.currentTimeMillis();
                if (lastConfigLoad == Long.MIN_VALUE || nowMs - lastConfigLoad >= 30_000L) {
                    lastConfigLoad = nowMs;
                    cfg = loadProps();
                }
                boolean enabledCfg = Boolean.parseBoolean(cfg.getProperty("enabled", "true").trim());
                long intervalMs = parseIntervalSeconds(cfg.getProperty("intervalSeconds", "3600")) * 1000L;
                if (!enabledCfg) {
                    state = "已在配置里关闭";
                } else if (nowMs - lastAttemptMs >= intervalMs || lastAttemptMs == 0) {
                    lastAttemptMs = nowMs;
                    String url = cfg.getProperty("url", "").trim();
                    long now = nowMs / 1000;
                    try {
                        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                                .timeout(Duration.ofSeconds(4))
                                .header("User-Agent", "HMR/3.6.6 (Minecraft mod)")
                                .GET().build();
                        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                        if (!running) return;
                        if (res.statusCode() == 200) {
                            Feed parsed = parse(res.body(), now);
                            if (parsed != null) {
                                feed = parsed;
                                state = "已连接 NOAA SWPC";
                                writeCache(parsed);
                            } else state = "公报格式无法解析";
                        } else state = "HTTP " + res.statusCode();
                    } catch (Exception ex) {
                        if (!running || Thread.currentThread().isInterrupted()) return;
                        state = "取数失败：" + ex.getClass().getSimpleName();
                    }
                }
                Thread.sleep(Math.min(Math.max(1000L, intervalMs), 30_000L));
            } catch (InterruptedException e) {
                return;
            } catch (Exception ex) {
                if (!running) return;
                state = "配置无法读取：" + ex.getClass().getSimpleName();
                try { Thread.sleep(10_000L); } catch (InterruptedException ie) { return; }
            }
        }
    }

    private static Properties defaultProps() {
        Properties cfg = new Properties();
        cfg.setProperty("enabled", "true");
        cfg.setProperty("url", "https://services.swpc.noaa.gov/text/wwv.txt");
        cfg.setProperty("intervalSeconds", "3600");
        return cfg;
    }

    private static Properties loadProps() {
        Properties cfg = defaultProps();
        try {
            if (Files.isRegularFile(config())) try (var in = Files.newInputStream(config())) { cfg.load(in); }
            else save(cfg);
        } catch (Exception ex) {
            state = "配置无法读取：" + ex.getClass().getSimpleName();
        }
        return cfg;
    }

    public static Feed parse(String text, long now) {
        Matcher f = FLUX.matcher(text), a = A_INDEX.matcher(text), k = K_INDEX.matcher(text);
        if (!f.find()) return null;
        double sfi = Double.parseDouble(f.group(1));
        double aIndex = a.find() ? Double.parseDouble(a.group(1)) : 0;
        double kp = k.find() ? Double.parseDouble(k.group(1)) : Math.clamp(aIndex / 10.0, 0, 9);
        if (!Double.isFinite(sfi) || sfi <= 0 || sfi > 400) return null;
        return new Feed(now, sfi, aIndex, kp, "NOAA SWPC wwv.txt");
    }

    private static void loadCache() {
        try {
            if (!Files.isRegularFile(cache())) return;
            JsonObject o = JsonParser.parseString(Files.readString(cache(), StandardCharsets.UTF_8)).getAsJsonObject();
            Feed f = new Feed(o.get("fetchedAt").getAsLong(), o.get("sfi").getAsDouble(),
                    o.has("aIndex") ? o.get("aIndex").getAsDouble() : 0,
                    o.has("kp") ? o.get("kp").getAsDouble() : 0,
                    o.has("source") ? o.get("source").getAsString() : "cache");
            if (f.sfi > 0) { feed = f; state = "使用上次缓存"; }
        } catch (Exception ignored) {
        }
    }

    private static void writeCache(Feed f) {
        try {
            Files.createDirectories(dir());
            JsonObject o = new JsonObject();
            o.addProperty("fetchedAt", f.fetchedAt());
            o.addProperty("sfi", f.sfi());
            o.addProperty("aIndex", f.aIndex());
            o.addProperty("kp", f.kp());
            o.addProperty("source", f.source());
            Path tmp = dir().resolve("space-weather.json.tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, cache(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, cache(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ignored) {
        }
    }

    private static void save(Properties p) {
        try {
            Files.createDirectories(dir());
            try (var out = Files.newOutputStream(config())) { p.store(out, "HamRadio live space weather (optional). enabled=false keeps the offline model."); }
        } catch (Exception ignored) {
        }
    }

    static String describe() {
        Feed f = feed;
        return String.format(Locale.ROOT, "%s  SFI %.0f  A %.0f  K %.0f", state, f.sfi(), f.aIndex(), f.kp());
    }

    private LiveSpaceWeather() {}
}
