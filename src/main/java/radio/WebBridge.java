package radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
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
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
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
    private static boolean enabled;
    private static String endpoint = "http://127.0.0.1:25572";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofMillis(800))
            .build();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "hamradio-web-bridge");
        t.setDaemon(true);
        return t;
    });
    private static long ticks;
    private static final AtomicBoolean pushBusy = new AtomicBoolean(false);
    private static final AtomicBoolean pollBusy = new AtomicBoolean(false);
    private static volatile Set<String> listening = Set.of();
    private static final Map<String, ByteArrayOutputStream> buffers = new ConcurrentHashMap<>();
    private static final Map<String, String[]> metas = new ConcurrentHashMap<>(); // mode, gain, snr, hz
    private static final Set<String> flushing = ConcurrentHashMap.newKeySet();

    private WebBridge() {}

    static void init() {
        Properties p = new Properties();
        for (Path path : new Path[]{
                FabricLoader.getInstance().getConfigDir().resolve("hamradio").resolve("web.properties"),
                Path.of("expham-web-bridge.properties")}) {
            if (Files.isRegularFile(path)) {
                try (InputStream in = Files.newInputStream(path)) {
                    p.load(in);
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "cannot read " + path, e);
                }
                break;
            }
        }
        enabled = Boolean.parseBoolean(p.getProperty("enabled", "true").trim());
        String url = p.getProperty("endpoint", endpoint).trim();
        if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        endpoint = url;
        if (enabled) LOG.info("Web bridge enabled -> " + endpoint);
    }

    static boolean hasListeners() {
        return enabled && !listening.isEmpty();
    }

    static Set<String> listening() {
        return enabled ? listening : Set.of();
    }

    /** Called from ServerTickEvents every tick. */
    static void tick(MinecraftServer server) {
        if (!enabled) return;
        ticks++;
        if (ticks % 4 == 0) { // 0.2 s
            if (pushBusy.compareAndSet(false, true)) {
                String json;
                try {
                    json = stateJson(server);
                } catch (Exception e) {
                    pushBusy.set(false);
                    LOG.log(Level.FINE, "state build failed", e);
                    return;
                }
                POOL.submit(() -> {
                    try {
                        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint + "/api/push"))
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
            POOL.submit(() -> {
                try {
                    HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint + "/api/listeners"))
                            .timeout(Duration.ofSeconds(2)).GET().build();
                    HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 200) {
                        var o = JsonParser.parseString(r.body()).getAsJsonObject();
                        Set<String> s = new HashSet<>();
                        if (o.has("devices")) for (var e : o.getAsJsonArray("devices")) s.add(e.getAsString());
                        if (!s.equals(listening)) listening = s;
                    }
                } catch (Exception ignored) {
                } finally {
                    pollBusy.set(false);
                }
            });
        }
        flushAudio();
    }

    private static String stateJson(MinecraftServer server) {
        JsonObject root = new JsonObject();
        JsonArray players = new JsonArray();
        JsonArray devices = new JsonArray();
        Set<String> seenBlocks = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            JsonObject o = new JsonObject();
            o.addProperty("uuid", p.getUUID().toString());
            o.addProperty("name", p.getGameProfile().name());
            o.addProperty("x", round(p.getX()));
            o.addProperty("y", round(p.getY()));
            o.addProperty("z", round(p.getZ()));
            o.addProperty("yaw", Math.round(p.getYRot()));
            o.addProperty("hp", Math.round(p.getHealth()));
            o.addProperty("dim", p.level().dimension().identifier().toString());
            players.add(o);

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
                JsonObject d = new JsonObject();
                d.addProperty("id", "h:" + p.getUUID());
                d.addProperty("type", "handheld");
                d.addProperty("name", p.getGameProfile().name() + " 的手持台");
                d.addProperty("model", hh.model.maker() + " " + hh.model.label());
                d.addProperty("player", p.getGameProfile().name());
                d.addProperty("x", round(p.getX()));
                d.addProperty("y", round(p.getY()));
                d.addProperty("z", round(p.getZ()));
                d.addProperty("dim", p.level().dimension().identifier().toString());
                d.addProperty("hz", t.currentHz());
                d.addProperty("mode", t.currentMode().name());
                devices.add(d);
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
                JsonObject o = new JsonObject();
                o.addProperty("id", id);
                boolean ground = d.kind != null && (d.kind.toLowerCase(Locale.ROOT).contains("station") || d.kind.toLowerCase(Locale.ROOT).contains("wx") || d.kind.toLowerCase(Locale.ROOT).contains("weather"));
                o.addProperty("type", ground ? "ground" : "block");
                String title;
                try {
                    title = d.getBlockState().getBlock().getName().getString();
                } catch (Exception e) {
                    title = d.kind;
                }
                o.addProperty("name", title);
                o.addProperty("model", d.kind);
                o.addProperty("x", pos.getX());
                o.addProperty("y", pos.getY());
                o.addProperty("z", pos.getZ());
                o.addProperty("dim", dim);
                o.addProperty("hz", d.tuning.currentHz());
                o.addProperty("mode", d.tuning.currentMode().name());
                devices.add(o);
            }
        }
        root.add("players", players);
        root.add("devices", devices);
        return RadioServer.JSON.toJson(root);
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** Audio received by a player's own handheld; copied only when selected on the website. */
    static void playerAudio(ServerPlayer p, byte[] data, Mode mode, float gain, float quality, long hz, double snr) {
        if (!enabled || data == null) return;
        String id = "h:" + p.getUUID();
        if (!listening.contains(id)) return;
        buffer(id, data, mode, gain, quality, hz, snr);
    }

    /** Audio received by a placed radio block (fixed station / ground station) selected on the website. */
    static void blockAudio(String id, byte[] data, Mode mode, float gain, float quality, long hz, double snr) {
        if (!enabled || data == null || !listening.contains(id)) return;
        buffer(id, data, mode, gain, quality, hz, snr);
    }

    private static void buffer(String id, byte[] data, Mode mode, float gain, float quality, long hz, double snr) {
        ByteArrayOutputStream out = buffers.computeIfAbsent(id, k -> new ByteArrayOutputStream(4096));
        synchronized (out) {
            out.write(data, 0, data.length);
        }
        metas.put(id, new String[]{mode.name(), String.format(Locale.ROOT, "%.2f", gain), String.format(Locale.ROOT, "%.1f", snr), Long.toString(hz), String.format(Locale.ROOT, "%.2f", quality)});
    }

    private static void flushAudio() {
        if (buffers.isEmpty()) return;
        for (String id : new ArrayList<>(buffers.keySet())) {
            if (!listening.contains(id)) {
                buffers.remove(id);
                metas.remove(id);
                continue;
            }
            ByteArrayOutputStream out = buffers.get(id);
            if (out == null) continue;
            byte[] pcm;
            synchronized (out) {
                if (out.size() < 960) continue; // at least 3 frames (60 ms)
                pcm = out.toByteArray();
                out.reset();
            }
            String[] m = metas.get(id);
            if (m == null || !flushing.add(id)) continue;
            String[] q = m;
            POOL.submit(() -> {
                try {
                    String url = endpoint + "/api/audio?device=" + enc(id) + "&mode=" + enc(q[0]) + "&gain=" + enc(q[1])
                            + "&snr=" + enc(q[2]) + "&hz=" + enc(q[3]) + "&quality=" + enc(q[4]);
                    HttpRequest req = HttpRequest.newBuilder(URI.create(url))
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