package radio.tower.tracking;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class TowerTrackingConfig {
   private static final Logger LOG = LoggerFactory.getLogger("HamRadio/TowerTracking");
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir();
   private static final Path FILE = CONFIG_DIR.resolve("hamradio-tower-tracking.json");
   String tleDirectory = "hamradio/tle";
   TowerTrackingConfig.Site site = new TowerTrackingConfig.Site();

   static String validate(double latitude, double longitude, double altitudeM, String name) {
      if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
         return "latitude must be finite and in [-90, 90] degrees";
      } else if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
         return "longitude must be finite and in [-180, 180] degrees";
      } else if (!Double.isFinite(altitudeM) || altitudeM < -1000.0 || altitudeM > 25000.0) {
         return "altitude must be finite and in [-1000, 25000] metres";
      } else if (name == null) {
         return "site name is required";
      } else {
         String n = name.trim();
         if (!n.isEmpty() && n.length() <= 64) {
            for (int i = 0; i < n.length(); i++) {
               if (Character.isISOControl(n.charAt(i))) {
                  return "site name contains control characters";
               }
            }

            return null;
         } else {
            return "site name must be 1..64 characters";
         }
      }
   }

   static TowerTrackingConfig load() {
      TowerTrackingConfig cfg = new TowerTrackingConfig();

      try {
         if (Files.isRegularFile(FILE) && Files.size(FILE) < 16384L) {
            TowerTrackingConfig parsed = (TowerTrackingConfig)GSON.fromJson(Files.readString(FILE, StandardCharsets.UTF_8), TowerTrackingConfig.class);
            if (parsed != null) {
               if (parsed.tleDirectory != null && !parsed.tleDirectory.isBlank() && parsed.tleDirectory.length() < 200) {
                  cfg.tleDirectory = parsed.tleDirectory;
               }

               if (parsed.site != null) {
                  if (parsed.site.valid()) {
                     cfg.site = parsed.site.copy();
                     cfg.site.name = parsed.site.name.trim();
                     cfg.site.configured = parsed.site.configured;
                  } else if (parsed.site.configured) {
                     LOG.warn(
                        "Ignoring invalid saved tracking station configuration: {}",
                        validate(parsed.site.latitude, parsed.site.longitude, parsed.site.altitudeM, parsed.site.name)
                     );
                  }
               }
            }
         }
      } catch (RuntimeException | IOException var2) {
         LOG.warn("Could not load {}; using defaults: {}", FILE, var2.toString());
      }

      return cfg;
   }

   void save() {
      try {
         Files.createDirectories(CONFIG_DIR);
         Path tmp = CONFIG_DIR.resolve("hamradio-tower-tracking.json.tmp");
         Files.writeString(tmp, GSON.toJson(this), StandardCharsets.UTF_8);

         try {
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var3) {
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var4) {
         LOG.error("Could not save tracking config {}", FILE, var4);
      }
   }

   Path tlePath() {
      Path dir = CONFIG_DIR.resolve(this.tleDirectory).normalize();
      Path config = CONFIG_DIR.toAbsolutePath().normalize();
      if (!dir.toAbsolutePath().normalize().startsWith(config)) {
         LOG.warn("tleDirectory '{}' escapes the server config directory; using default", this.tleDirectory);
         dir = CONFIG_DIR.resolve("hamradio/tle").normalize();
      }

      return dir;
   }

   Path libraryStatePath() {
      return CONFIG_DIR.resolve("hamradio/tower-tracking-library.json");
   }

   static Path configFile() {
      return FILE;
   }

   static final class Site {
      boolean configured;
      String name = "";
      double latitude;
      double longitude;
      double altitudeM;

      TowerTrackingConfig.Site copy() {
         TowerTrackingConfig.Site s = new TowerTrackingConfig.Site();
         s.configured = this.configured;
         s.name = this.name;
         s.latitude = this.latitude;
         s.longitude = this.longitude;
         s.altitudeM = this.altitudeM;
         return s;
      }

      boolean valid() {
         return TowerTrackingConfig.validate(this.latitude, this.longitude, this.altitudeM, this.name) == null;
      }
   }
}
