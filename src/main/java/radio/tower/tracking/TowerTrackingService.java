package radio.tower.tracking;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.Disconnect;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import radio.orbit.Orbit;

public final class TowerTrackingService {
   private static final Gson GSON = new GsonBuilder().create();
   private static final Map<UUID, TowerTrackingService.Viewer> VIEWERS = new HashMap<>();
   private static final Map<TowerTrackingService.PassKey, TowerTrackingService.PassResult> PASS_CACHE = new ConcurrentHashMap<>();
   private static final Set<TowerTrackingService.PassKey> PASS_PENDING = ConcurrentHashMap.newKeySet();
   private static final Map<UUID, Long> RATE = new HashMap<>();
   private static final ExecutorService PASS_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "hamradio-tower-pass");
      t.setDaemon(true);
      return t;
   });
   private static MinecraftServer server;
   private static TowerTrackingConfig config;
   private static TleLibrary library;
   private static long tick;
   private static long revision;
   private static boolean stopped = true;

   private TowerTrackingService() {
   }

   static void register() {
      ServerLifecycleEvents.SERVER_STARTED.register(TowerTrackingService::start);
      ServerLifecycleEvents.SERVER_STOPPED.register(TowerTrackingService::stop);
      ServerPlayConnectionEvents.DISCONNECT.register((Disconnect)(handler, server) -> {
         VIEWERS.remove(handler.player.getUUID());
         RATE.remove(handler.player.getUUID());
      });
      ServerTickEvents.END_SERVER_TICK.register(TowerTrackingService::tick);
   }

   private static synchronized void start(MinecraftServer s) {
      server = s;
      config = TowerTrackingConfig.load();
      library = new TleLibrary();
      library.initialize(config.tlePath(), config.libraryStatePath());
      library.reload(Instant.now().getEpochSecond());
      PASS_CACHE.clear();
      PASS_PENDING.clear();
      VIEWERS.clear();
      RATE.clear();
      tick = 0L;
      revision = 1L;
      stopped = false;
   }

   private static synchronized void stop(MinecraftServer s) {
      stopped = true;
      VIEWERS.clear();
      PASS_PENDING.clear();
      PASS_CACHE.clear();
      if (library != null) {
         library.saveState();
      }

      if (config != null) {
         config.save();
      }

      server = null;
   }

   private static void tick(MinecraftServer ignored) {
      if (!stopped && server != null && !VIEWERS.isEmpty()) {
         tick++;
         if (tick % 20L == 0L) {
            long now = Instant.now().getEpochSecond();

            for (UUID uuid : new ArrayList<>(VIEWERS.keySet())) {
               ServerPlayer player = server.getPlayerList().getPlayer(uuid);
               if (player != null) {
                  send(player, true, now);
               }
            }
         }
      }
   }

   public static void openScreen(ServerPlayer player, BlockPos origin) {
      if (!stopped && library != null) {
         TowerTrackingService.Viewer old = VIEWERS.get(player.getUUID());
         int selected = old == null ? 0 : old.selectedId();
         if (library.get(selected) == null) {
            List<TleLibrary.TleRecord> all = library.snapshot();
            selected = all.isEmpty() ? 0 : all.get(0).id();
         }

         VIEWERS.put(player.getUUID(), new TowerTrackingService.Viewer(selected, origin));
         RATE.remove(player.getUUID());
         long now = Instant.now().getEpochSecond();
         send(player, true, now);
         schedulePass(selected, now);
      }
   }

   static void onAction(ServerPlayer player, String op, int id) {
      if (!stopped && library != null && op != null) {
         if ("close".equals(op)) {
            RATE.remove(player.getUUID());
            VIEWERS.remove(player.getUUID());
         } else {
            long nowTick = tick;
            Long last = RATE.get(player.getUUID());
            if (last == null || nowTick - last >= 3L) {
               RATE.put(player.getUUID(), nowTick);
               TowerTrackingService.Viewer viewer = VIEWERS.get(player.getUUID());
               if (viewer != null) {
                  if ("select".equals(op) && library.get(id) != null) {
                     VIEWERS.put(player.getUUID(), new TowerTrackingService.Viewer(id, viewer.origin()));
                  } else if (!"refresh".equals(op)) {
                     return;
                  }

                  long now = Instant.now().getEpochSecond();
                  PASS_CACHE.entrySet().removeIf(e -> e.getKey().id() == ("select".equals(op) ? id : viewer.selectedId()));
                  send(player, true, now);
                  schedulePass(VIEWERS.get(player.getUUID()).selectedId(), now);
               }
            }
         }
      }
   }

   static TleLibrary.ImportReport reload() {
      long now = Instant.now().getEpochSecond();
      PASS_CACHE.clear();
      PASS_PENDING.clear();
      TleLibrary.ImportReport report = library.reload(now);
      revision++;
      broadcast(now);
      return report;
   }

   static TleLibrary.ImportReport importFile(String name) {
      long now = Instant.now().getEpochSecond();
      PASS_CACHE.clear();
      PASS_PENDING.clear();
      TleLibrary.ImportReport report = library.importFile(name, now);
      revision++;
      broadcast(now);
      return report;
   }

   static TleLibrary.TleRecord remove(int id) {
      TleLibrary.TleRecord removed = library.remove(id);
      if (removed != null) {
         PASS_CACHE.clear();
         PASS_PENDING.clear();
         broadcast(Instant.now().getEpochSecond());
      }

      if (removed != null) {
         revision++;
      }

      return removed;
   }

   static TleLibrary library() {
      return library;
   }

   static TowerTrackingConfig config() {
      return config;
   }

   static String setStation(double lat, double lon, double alt, String name) {
      String error = TowerTrackingConfig.validate(lat, lon, alt, name);
      if (error != null) {
         return error;
      } else {
         config.site.configured = true;
         config.site.latitude = lat;
         config.site.longitude = lon;
         config.site.altitudeM = alt;
         config.site.name = name.trim();
         config.save();
         PASS_CACHE.clear();
         PASS_PENDING.clear();
         revision++;
         broadcast(Instant.now().getEpochSecond());
         return null;
      }
   }

   static void clearStation() {
      config.site.configured = false;
      config.save();
      PASS_CACHE.clear();
      PASS_PENDING.clear();
      revision++;
      broadcast(Instant.now().getEpochSecond());
   }

   static JsonObject status(int id, long now) {
      JsonObject o = new JsonObject();
      TleLibrary.TleRecord r = library.get(id);
      if (r == null) {
         o.addProperty("statusCode", "NO_TLE");
         o.addProperty("lookAvailable", false);
         o.addProperty("autoTrackEligible", false);
         return o;
      } else {
         o.addProperty("id", r.id());
         o.addProperty("name", r.name());
         o.addProperty("format", r.format());
         o.addProperty("status", r.status(now));
         o.addProperty("fresh", r.fresh(now));
         o.addProperty("ageSec", r.ageSeconds(now));
         o.addProperty("epochUtc", r.epochUtc());
         o.addProperty("source", r.sourceLabel());
         o.addProperty("sha256", r.dataSha256());
         o.addProperty("fileName", r.fileName());
         o.addProperty("autoTrackEligible", false);
         if (config != null && config.site.configured) {
            try {
               Orbit.Look look = r.orbit().look(now, observer());
               if (look == null) {
                  throw new IllegalStateException("ORBIT_ERROR");
               }

               o.addProperty("az", look.az());
               o.addProperty("el", look.el());
               o.addProperty("rangeKm", look.range());
               o.addProperty("above", look.el() > 0.0);
               o.addProperty("lookAvailable", true);
               o.addProperty("statusCode", "OK");
            } catch (RuntimeException var6) {
               o.addProperty("lookAvailable", false);
               o.addProperty("lookError", "ORBIT_ERROR");
               o.addProperty("statusCode", "ORBIT_ERROR");
            }

            return o;
         } else {
            o.addProperty("lookAvailable", false);
            o.addProperty("lookError", "NO_SITE");
            o.addProperty("statusCode", "NO_SITE");
            return o;
         }
      }
   }

   static TowerTrackingService.PassResult nextPass(int id, long now) {
      TleLibrary.TleRecord r = library.get(id);
      if (r == null) {
         return TowerTrackingService.PassResult.unavailable("NO_TLE");
      } else if (!r.fresh(now)) {
         return TowerTrackingService.PassResult.unavailable("STALE_TLE");
      } else if (config != null && config.site.configured) {
         try {
            List<Orbit.Pass> passes = r.orbit().passes(now, observer());
            if (passes.isEmpty()) {
               return new TowerTrackingService.PassResult("NONE", "NO_PASS", null, null, null, null, now);
            } else {
               Orbit.Pass p = passes.get(0);
               return new TowerTrackingService.PassResult(
                  "READY", "", p, r.orbit().look(p.rise(), observer()), r.orbit().look(p.peak(), observer()), r.orbit().look(p.set(), observer()), now
               );
            }
         } catch (RuntimeException var6) {
            return TowerTrackingService.PassResult.unavailable("ORBIT_ERROR");
         }
      } else {
         return TowerTrackingService.PassResult.unavailable("NO_SITE");
      }
   }

   private static Orbit.Observer observer() {
      return new Orbit.Observer(config.site.latitude, config.site.longitude, config.site.altitudeM / 1000.0);
   }

   private static String siteSignature() {
      return config.site.name + ":" + config.site.latitude + ":" + config.site.longitude + ":" + config.site.altitudeM;
   }

   private static void schedulePass(int id, long now) {
      if (id != 0 && PASS_PENDING.size() < 8) {
         TleLibrary.TleRecord r = library.get(id);
         if (r != null && r.fresh(now) && config != null && config.site.configured) {
            TowerTrackingService.PassKey key = new TowerTrackingService.PassKey(id, r.dataSha256(), siteSignature());
            TowerTrackingService.PassResult cached = PASS_CACHE.get(key);
            if (cached == null || now - cached.computedAt() > 300L) {
               if (PASS_PENDING.add(key)) {
                  PASS_EXECUTOR.submit(() -> {
                     TowerTrackingService.PassResult result = nextPass(id, Instant.now().getEpochSecond());
                     if (!stopped && server != null) {
                        server.execute(() -> {
                           if (!stopped) {
                              PASS_CACHE.put(key, result);
                              broadcast(Instant.now().getEpochSecond());
                           }

                           PASS_PENDING.remove(key);
                        });
                     } else {
                        PASS_PENDING.remove(key);
                     }
                  });
               }
            }
         }
      }
   }

   private static void send(ServerPlayer player, boolean open, long now) {
      if (ServerPlayNetworking.canSend(player, TowerTrackingNetwork.State.TYPE)) {
         String json = GSON.toJson(buildState(player, open, now));
         if (json.length() <= 32768) {
            ServerPlayNetworking.send(player, new TowerTrackingNetwork.State(json));
         }
      }
   }

   private static void broadcast(long now) {
      if (server != null) {
         for (UUID uuid : new ArrayList<>(VIEWERS.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p != null) {
               send(p, true, now);
            }
         }
      }
   }

   private static JsonObject buildState(ServerPlayer player, boolean open, long now) {
      JsonObject root = new JsonObject();
      root.addProperty("open", open);
      root.addProperty("readOnly", true);
      root.addProperty("nowUtc", now);
      TowerTrackingService.Viewer viewer = VIEWERS.get(player.getUUID());
      int selected = viewer == null ? 0 : viewer.selectedId();
      root.addProperty("selectedId", selected);
      root.addProperty("libraryRevision", revision);
      JsonObject station = new JsonObject();
      station.addProperty("configured", config != null && config.site.configured);
      if (config != null) {
         station.addProperty("name", config.site.name);
         station.addProperty("latitude", config.site.latitude);
         station.addProperty("longitude", config.site.longitude);
         station.addProperty("altitudeM", config.site.altitudeM);
      }

      root.add("station", station);
      if (config == null || !config.site.configured) {
         root.addProperty("stationError", "NO_SITE");
      }

      JsonArray sats = new JsonArray();
      if (library != null) {
         for (TleLibrary.TleRecord r : library.snapshot()) {
            JsonObject s = new JsonObject();
            s.addProperty("id", r.id());
            s.addProperty("name", r.name());
            s.addProperty("epochUtc", r.epochUtc());
            s.addProperty("ageSec", r.ageSeconds(now));
            s.addProperty("fresh", r.fresh(now));
            s.addProperty("status", r.status(now));
            sats.add(s);
         }
      }

      root.add("satellites", sats);
      TleLibrary.TleRecord r = library == null ? null : library.get(selected);
      if (r != null) {
         JsonObject detail = new JsonObject();
         detail.addProperty("id", r.id());
         detail.addProperty("name", r.name());
         detail.addProperty("format", r.format());
         detail.addProperty("fileName", r.fileName());
         detail.addProperty("sourceLabel", r.sourceLabel());
         detail.addProperty("sourceSha256", r.sourceSha256());
         detail.addProperty("dataSha256", r.dataSha256());
         detail.addProperty("epochUtc", r.epochUtc());
         detail.addProperty("ageSec", r.ageSeconds(now));
         detail.addProperty("retrievedAtUtc", r.retrievedAtUtc());
         detail.addProperty("importedAtUtc", r.importedAtUtc());
         detail.addProperty("fresh", r.fresh(now));
         detail.addProperty("status", r.status(now));
         detail.addProperty("lookAvailable", false);
         detail.addProperty("autoTrackEligible", false);
         if (config != null && config.site.configured) {
            try {
               Orbit.Look look = r.orbit().look(now, observer());
               if (look != null) {
                  detail.addProperty("lookAvailable", true);
                  detail.addProperty("az", look.az());
                  detail.addProperty("el", look.el());
                  detail.addProperty("rangeKm", look.range());
                  detail.addProperty("aboveHorizon", look.el() > 0.0);
               } else {
                  detail.addProperty("lookError", "ORBIT_ERROR");
               }
            } catch (RuntimeException var13) {
               detail.addProperty("lookError", "ORBIT_ERROR");
            }
         } else {
            detail.addProperty("lookError", "NO_SITE");
         }

         root.add("detail", detail);
         schedulePass(selected, now);
         TowerTrackingService.PassKey key = config != null && config.site.configured
            ? new TowerTrackingService.PassKey(selected, r.dataSha256(), siteSignature())
            : null;
         TowerTrackingService.PassResult pass = key == null
            ? TowerTrackingService.PassResult.unavailable("NO_SITE")
            : (!r.fresh(now) ? TowerTrackingService.PassResult.unavailable("STALE_TLE") : PASS_CACHE.get(key));
         if (pass == null) {
            pass = new TowerTrackingService.PassResult("PENDING", "", null, null, null, null, now);
         }

         root.add("pass", passJson(pass));
      } else {
         root.add("detail", null);
         root.add("pass", passJson(TowerTrackingService.PassResult.unavailable("NO_TLE")));
      }

      return root;
   }

   private static JsonObject passJson(TowerTrackingService.PassResult p) {
      JsonObject o = new JsonObject();
      o.addProperty("state", p.state());
      o.addProperty("reason", p.reason());
      o.addProperty("computedAtUtc", p.computedAt());
      if (p.pass() != null) {
         o.addProperty("riseUtc", p.pass().rise());
         o.addProperty("peakUtc", p.pass().peak());
         o.addProperty("setUtc", p.pass().set());
         o.addProperty("maxEl", p.pass().max());
         if (p.rise() != null) {
            o.addProperty("riseAz", p.rise().az());
         }

         if (p.peak() != null) {
            o.addProperty("peakAz", p.peak().az());
         }

         if (p.set() != null) {
            o.addProperty("setAz", p.set().az());
         }
      }

      return o;
   }

   private record PassKey(int id, String dataSha, String site) {
   }

   record PassResult(String state, String reason, Orbit.Pass pass, Orbit.Look rise, Orbit.Look peak, Orbit.Look set, long computedAt) {
      static TowerTrackingService.PassResult unavailable(String reason) {
         return new TowerTrackingService.PassResult("UNAVAILABLE", reason, null, null, null, null, Instant.now().getEpochSecond());
      }
   }

   private record Viewer(int selectedId, BlockPos origin) {
   }
}
