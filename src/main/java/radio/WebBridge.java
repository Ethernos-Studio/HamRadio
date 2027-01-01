package radio;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import radio.RadioCatalog.Mode;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Server side bridge for the EXPHAMserver website (expham-web).
 * Pushes online players + radio devices every 0.2 s and copies the audio frames of
 * the receivers selected on the website. Listening on the web never consumes FE:
 * audio is only duplicated from frames that the mod already computes, no session or
 * battery is created or charged for a web listener.
 */
public final class WebBridge {
    private static final Logger LOG = Logger.getLogger("HamRadio-Web");
    private static final Gson GSON = new Gson();
    private static boolean enabled;
    private static volatile boolean bridgeActive;
    private static String endpoint = "http://127.0.0.1:25572";
    private static String token = "";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(800))
            .build();

    /** 状态推送与监听轮询专用线程池，不与音频上传争抢线程。 */
    private static final ExecutorService STATE_POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "hamradio-web-state");
        t.setDaemon(true);
        return t;
    });
    /** 音频上传专用线程池：多路监听并发上传时不会饿死状态推送与监听列表轮询。 */
    private static final ExecutorService AUDIO_POOL = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "hamradio-web-audio");
        t.setDaemon(true);
        return t;
    });

    private static final int MAX_BUFFER_BYTES = 64 * 1024;

    private static long ticks;
    private static final AtomicBoolean pushBusy = new AtomicBoolean(false);
    private static final AtomicBoolean pollBusy = new AtomicBoolean(false);
    private static volatile Set<String> listening = Set.of();
    private static final Map<String, ByteArrayOutputStream> buffers = new ConcurrentHashMap<>();
    private static final Map<String, String[]> metas = new ConcurrentHashMap<>(); // mode, gain, snr, hz
    private static final Set<String> flushing = ConcurrentHashMap.newKeySet();

    /** 主线程采集的纯 Java 快照，序列化成 JSON 放到后台线程做，避免在 tick 线程构建 Gson 树。 */
    private record PlayerSnap(String uuid, String name, double x, double y, double z, long yaw, long hp, String dim) {}
    private record DevSnap(String id, String type, String name, String model, String player,
                           double x, double y, double z, String dim, long hz, String mode) {}
    private record StateSnap(List<PlayerSnap> players, List<DevSnap> devices) {}

    private WebBridge() {}

    static void init() {
        Properties p = new Properties();
        Path primary = FabricLoader.getInstance().getConfigDir().resolve("hamradio").resolve("web.properties");
        Path legacy = Path.of("expham-web-bridge.properties");
        boolean primaryExists = Files.isRegularFile(primary);
        Path chosen = null;
        for (Path path : new Path[]{primary, legacy}) {
            if (Files.isRegularFile(path)) {
                chosen = path;
                try (InputStream in = Files.newInputStream(path)) {
                    p.load(in);
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "cannot read " + path, e);
                }
                break;
            }
        }
        if (chosen == null) {
            // Opt-in: writing player coordinates and radio state off-process is disabled until the admin enables it.
            p.setProperty("enabled", "false");
            p.setProperty("endpoint", endpoint);
            p.setProperty("token", "");
            saveDefaultProperties(primary, p);
        }
        enabled = Boolean.parseBoolean(p.getProperty("enabled", "false").trim());
        String url = p.getProperty("endpoint", endpoint).trim();
        if (url.endsWith("/") && url.length() > 1) url = url.substring(0, url.length() - 1);
        endpoint = url;
        token = p.getProperty("token", "").trim();
        bridgeActive = enabled && (token.length() > 0 || isLoopbackEndpoint(endpoint));
        if (enabled && !bridgeActive) {
            LOG.warning("[HMR] WebBridge 已配置为非本机地址但未设置 token，出于隐私与鉴权保护已暂停推送；请在 web.properties 配置 token 或改用本机地址。");
        } else if (bridgeActive) {
            LOG.info("[HMR] Web bridge enabled -> " + endpoint + (token.isEmpty() ? " (loopback, no token)" : " (token set)"));
        }
    }

    private static void saveDefaultProperties(Path target, Properties p) {
        try {
            Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                p.store(out, "HamRadio web bridge. token: optional push token matching expham-web push_token.");
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "cannot write default " + target, e);
        }
    }

    private static HttpRequest.Builder withAuth(HttpRequest.Builder b) {
        if (!token.isEmpty()) b.header("X-HamRadio-Token", token);
        return b;
    }

    /** Pure loopback check used to decide whether an empty token is acceptable. */
    static boolean isLoopbackEndpoint(String url) { return BridgeRules.isLoopbackEndpoint(url); }

    static boolean hasListeners() {
        return bridgeActive && !listening.isEmpty();
    }

    static Set<String> listening() {
        return bridgeActive ? listening : Set.of();
    }

    /** Called from ServerTickEvents every tick. */
    static void tick(MinecraftServer server) {
        if (!bridgeActive) return;
        ticks++;
        if (ticks % 4 == 0) { // 0.2 s
            if (pushBusy.compareAndSet(false, true)) {
                StateSnap snap;
                try {
                    snap = snapshot(server);
                } catch (Exception e) {
                    pushBusy.set(false);
                    LOG.log(Level.FINE, "state snapshot failed", e);
                    return;
                }
                STATE_POOL.submit(() -> {
                    try {
                        String json = GSON.toJson(snap);
                        HttpRequest req = withAuth(HttpRequest.newBuilder(URI.create(endpoint + "/api/push")))
                                .timeout(Duration.ofSeconds(3))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(json)).build();
                        HTTP.send(req, HttpResponse.BodyHandlers.discarding());
                    } catch (Exception ignored) {
                    } finally {
                        pushBusy.set(false);
                    }
                });
            }
        }
        if (ticks % 10 == 0 && pollBusy.compareAndSet(false, true)) { // 0.5 s
            STATE_POOL.submit(() -> {
                try {
                    HttpRequest req = withAuth(HttpRequest.newBuilder(URI.create(endpoint + "/api/listeners")))
                            .timeout(Duration.ofSeconds(2)).GET().build();
                    HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 200) {
                        var o = JsonParser.parseString(r.body()).getAsJsonObject();
                        Set<String> s = new HashSet<>();
                        if (o.has("devices") && o.get("devices").isJsonArray())
                            for (var e : o.getAsJsonArray("devices")) s.add(e.getAsString());
                        if (!s.equals(listening)) listening = Set.copyOf(s);
                    }
                } catch (Exception ignored) {
                } finally {
                    pollBusy.set(false);
                }
            });
        }
        flushAudio();
    }

    /** Runs on the server thread; only reads plain values, no Gson allocation tree here. */
    private static StateSnap snapshot(MinecraftServer server) {
        List<PlayerSnap> players = new ArrayList<>();
        List<DevSnap> devices = new ArrayList<>();
        Set<String> seenBlocks = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            String name = p.getGameProfile().name();
            String dim = p.level().dimension().identifier().toString();
            players.add(new PlayerSnap(p.getUUID().toString(), name, round(p.getX()), round(p.getY()), round(p.getZ()),
                    Math.round(p.getYRot()), Math.round(p.getHealth()), dim));

            // handheld radios carried by the player (inventory includes both hands)
            var inv = p.getInventory();
            for (int slot = 0; slot < inv.getContainerSize(); slot++) {
                ItemStack it = inv.getItem(slot);
                if (it == null || it.isEmpty() || !(it.getItem() instanceof GearItems.Handheld hh)) continue;
                Tuning t;
                try {
                    t = Tuning.read(GearItems.data(it), hh.model);
                } catch (Exception e) {
                    continue;
                }
                devices.add(new DevSnap("h:" + p.getUUID(), "handheld", name + " 的手持台",
                        hh.model.maker() + " " + hh.model.label(), name,
                        round(p.getX()), round(p.getY()), round(p.getZ()), dim, t.currentHz(), t.currentMode().name()));
                break;
            }
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (Device d : Device.loaded(level)) {
                if (!d.radio() || d.tuning == null || !d.enabled) continue;
                String id = "d:" + d.serial;
                if (!seenBlocks.add(id)) continue;
                String dim = level.dimension().identifier().toString();
                BlockPos pos = d.getBlockPos();
                String kind = d.kind == null ? "" : d.kind;
                String low = kind.toLowerCase(Locale.ROOT);
                boolean ground = low.contains("station") || low.contains("wx") || low.contains("weather");
                String title;
                try {
                    title = d.getBlockState().getBlock().getName().getString();
                } catch (Exception e) {
                    title = kind;
                }
                devices.add(new DevSnap(id, ground ? "ground" : "block", title, kind, null,
                        pos.getX(), pos.getY(), pos.getZ(), dim, d.tuning.currentHz(), d.tuning.currentMode().name()));
            }
        }
        return new StateSnap(players, devices);
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** Audio received by a player's own handheld; copied only when selected on the website. */
    static void playerAudio(ServerPlayer p, byte[] data, Mode mode, float gain, float quality, long hz, double snr) {
        if (!bridgeActive || data == null) return;
        String id = "h:" + p.getUUID();
        if (!listening.contains(id)) return;
        buffer(id, data, mode, gain, quality, hz, snr);
    }

    /** Audio received by a placed radio block (fixed station / ground station) selected on the website. */
    static void blockAudio(String id, byte[] data, Mode mode, float gain, float quality, long hz, double snr) {
        if (!bridgeActive || data == null || !listening.contains(id)) return;
        buffer(id, data, mode, gain, quality, hz, snr);
    }

    private static void buffer(String id, byte[] data, Mode mode, float gain, float quality, long hz, double snr) {
        ByteArrayOutputStream out = buffers.computeIfAbsent(id, k -> new ByteArrayOutputStream(4096));
        synchronized (out) {
            if (out.size() + data.length > MAX_BUFFER_BYTES) out.reset(); // 防止接口黑洞时内存无限涨
            out.write(data, 0, data.length);
        }
        metas.put(id, new String[]{mode.name(), String.format(Locale.ROOT, "%.2f", gain), String.format(Locale.ROOT, "%.1f", snr), Long.toString(hz), String.format(Locale.ROOT, "%.2f", quality)});
    }

    /** Flush any short leftover tail frames (< 60 ms) when a transmission ends so the last syllable is not stranded. */
    static void flushRemainingAudio() {
        if (bridgeActive) flushAudio(true);
    }

    private static void flushAudio() { flushAudio(false); }

    private static void flushAudio(boolean force) {
        if (!bridgeActive || buffers.isEmpty()) return;
        for (String id : new ArrayList<>(buffers.keySet())) {
            if (!listening.contains(id)) {
                buffers.remove(id);
                metas.remove(id);
                continue;
            }
            ByteArrayOutputStream out = buffers.get(id);
            if (out == null) continue;
            synchronized (out) {
                if (out.size() == 0 || (!force && out.size() < 960)) continue; // steady stream batches >= 3 frames (60 ms)
            }
            String[] m = metas.get(id);
            if (m == null || !flushing.add(id)) continue; // 上一包还在传时不丢这包，留在缓冲里下一轮再发
            byte[] pcm;
            synchronized (out) {
                pcm = out.toByteArray();
                out.reset();
            }
            String[] q = m;
            AUDIO_POOL.submit(() -> {
                try {
                    String url = endpoint + "/api/audio?device=" + enc(id) + "&mode=" + enc(q[0]) + "&gain=" + enc(q[1])
                            + "&snr=" + enc(q[2]) + "&hz=" + enc(q[3]) + "&quality=" + enc(q[4]);
                    HttpRequest req = withAuth(HttpRequest.newBuilder(URI.create(url)))
                            .timeout(Duration.ofSeconds(2))
                            .header("Content-Type", "application/octet-stream")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(pcm)).build();
                    HTTP.send(req, HttpResponse.BodyHandlers.discarding());
                } catch (Exception ignored) {
                } finally {
                    flushing.remove(id);
                }
            });
        }
    }

    private static String enc(String s) {
        return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
