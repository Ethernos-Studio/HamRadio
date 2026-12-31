package radio.tower.tracking;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import radio.orbit.Orbit;

final class TleLibrary {
   private static final Logger LOG = LoggerFactory.getLogger("HamRadio/TowerTracking");
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   static final int MAX_FILE_BYTES = 65536;
   static final int MAX_FILES = 64;
   static final int MAX_RECORDS = 64;
   static final int MAX_NAME = 64;
   private final LinkedHashMap<Integer, TleLibrary.TleRecord> active = new LinkedHashMap<>();
   private Path dir = Path.of("hamradio/tle");
   private Path statePath = Path.of("hamradio/tower-tracking-library.json");

   void initialize(Path directory, Path stateFile) {
      this.dir = directory;
      this.statePath = stateFile;
      this.loadState();
   }

   synchronized TleLibrary.ImportReport reload(long now) {
      List<Path> files = new ArrayList<>();

      try {
         Files.createDirectories(this.dir);

         try (Stream<Path> stream = Files.list(this.dir)) {
            stream.filter(x$0 -> Files.isRegularFile(x$0))
               .filter(TleLibrary::isCandidateName)
               .sorted(Comparator.comparing(p -> p.getFileName().toString()))
               .forEach(files::add);
         }
      } catch (IOException var9) {
         TleLibrary.ImportReport r = new TleLibrary.ImportReport();
         r.active = this.active.size();
         r.entry(this.dir, "INVALID", 0, "TLE directory unreadable: " + var9.getMessage());
         r.invalid++;
         return r;
      }

      TleLibrary.ImportReport report = this.applyFiles(files, now);
      report.active = this.active.size();
      this.saveState();
      return report;
   }

   synchronized TleLibrary.ImportReport importFile(String fileName, long now) {
      TleLibrary.ImportReport report = new TleLibrary.ImportReport();
      if (!safeFileName(fileName)) {
         report.active = this.active.size();
         report.entry(null, "INVALID", 0, "unsafe or unsupported file name (only a plain .tle/.txt/.json file in the TLE directory is allowed)");
         report.invalid++;
         return report;
      } else if (!fileName.equalsIgnoreCase("sources.json") && !fileName.startsWith(".")) {
         Path p = this.dir.resolve(fileName).normalize();
         if (p.startsWith(this.dir.normalize()) && Files.isRegularFile(p)) {
            report = this.applyFiles(List.of(p), now);
            report.active = this.active.size();
            this.saveState();
            return report;
         } else {
            report.active = this.active.size();
            report.entry(null, "INVALID", 0, "file not found in TLE directory");
            report.invalid++;
            return report;
         }
      } else {
         report.active = this.active.size();
         report.entry(null, "INVALID", 0, "reserved file name");
         report.invalid++;
         return report;
      }
   }

   synchronized TleLibrary.TleRecord remove(int id) {
      TleLibrary.TleRecord old = this.active.remove(id);
      if (old != null) {
         this.saveState();
      }

      return old;
   }

   synchronized TleLibrary.TleRecord get(int id) {
      return this.active.get(id);
   }

   synchronized List<TleLibrary.TleRecord> snapshot() {
      return new ArrayList<>(this.active.values());
   }

   synchronized int size() {
      return this.active.size();
   }

   synchronized void saveState() {
      try {
         Files.createDirectories(this.statePath.getParent());
         JsonObject root = new JsonObject();
         root.addProperty("version", 1);
         JsonArray records = new JsonArray();

         for (TleLibrary.TleRecord r : this.active.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", r.id());
            o.addProperty("name", r.name());
            o.addProperty("format", r.format());
            o.addProperty("raw", r.raw());
            o.addProperty("dataSha256", r.dataSha256());
            o.addProperty("sourceSha256", r.sourceSha256());
            o.addProperty("sourceLabel", r.sourceLabel());
            o.addProperty("epochUtc", r.epochUtc());
            o.addProperty("retrievedAtUtc", r.retrievedAtUtc());
            o.addProperty("importedAtUtc", r.importedAtUtc());
            o.addProperty("fileName", r.fileName());
            records.add(o);
         }

         root.add("records", records);
         Path tmp = this.statePath.resolveSibling(this.statePath.getFileName() + ".tmp");
         Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);

         try {
            Files.move(tmp, this.statePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (IOException var6) {
            Files.move(tmp, this.statePath, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (IOException var7) {
         LOG.error("Could not save TLE library state {}", this.statePath, var7);
      }
   }

   private void loadState() {
      if (Files.isRegularFile(this.statePath)) {
         try {
            JsonElement rootEl = JsonParser.parseString(Files.readString(this.statePath, StandardCharsets.UTF_8));
            if (!rootEl.isJsonObject()) {
               return;
            }

            JsonElement recordsEl = rootEl.getAsJsonObject().get("records");
            if (recordsEl == null || !recordsEl.isJsonArray()) {
               return;
            }

            for (JsonElement el : recordsEl.getAsJsonArray()) {
               if (el.isJsonObject()) {
                  try {
                     JsonObject o = el.getAsJsonObject();
                     int id = o.get("id").getAsInt();
                     String name = sanitizeName(string(o, "name", "NORAD " + id), id);
                     String format = string(o, "format", "").toUpperCase(Locale.ROOT);
                     String raw = string(o, "raw", "");
                     String dataSha = string(o, "dataSha256", "");
                     if (!dataSha.equalsIgnoreCase(sha256(raw))) {
                        LOG.warn("Skipping TLE state record {} with inconsistent data hash", id);
                     } else {
                        Orbit orbit = restoreOrbit(format, raw, id);
                        TleLibrary.TleRecord rec = new TleLibrary.TleRecord(
                           id,
                           name,
                           format,
                           raw,
                           dataSha.toLowerCase(Locale.ROOT),
                           string(o, "sourceSha256", ""),
                           string(o, "sourceLabel", "local file"),
                           orbit.epoch(),
                           o.has("retrievedAtUtc") ? o.get("retrievedAtUtc").getAsLong() : 0L,
                           o.has("importedAtUtc") ? o.get("importedAtUtc").getAsLong() : orbit.epoch(),
                           string(o, "fileName", "-"),
                           orbit
                        );
                        if (this.active.size() < 64) {
                           this.active.put(id, rec);
                        }
                     }
                  } catch (RuntimeException var13) {
                     LOG.warn("Skipping invalid TLE state record: {}", var13.toString());
                  }
               }
            }
         } catch (RuntimeException | IOException var14) {
            LOG.warn("Could not load TLE state {}: {}", this.statePath, var14.toString());
         }
      }
   }

   private static Orbit restoreOrbit(String format, String raw, int id) {
      if (format.equals("OMM")) {
         JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
         return parseOmm(obj, id);
      } else {
         String[] lines = raw.split("\\n", -1);
         if (lines.length == 2 && lines[0].length() == 69 && lines[1].length() == 69) {
            return new Orbit(lines[0], lines[1], id);
         } else {
            throw new IllegalArgumentException("Bad saved TLE raw data");
         }
      }
   }

   private TleLibrary.ImportReport applyFiles(List<Path> files, long now) {
      TleLibrary.ImportReport report = new TleLibrary.ImportReport();
      Map<String, TleLibrary.Sidecar> sidecar = this.loadSidecar();
      int fileCount = 0;

      for (Path p : files) {
         if (fileCount >= 64) {
            report.entry(p, "INVALID", 0, "too many files in TLE directory (limit 64)");
            report.invalid++;
         } else {
            fileCount++;
            report.files++;
            String fileName = p.getFileName().toString();

            long fileModified;
            byte[] bytes;
            try {
               if (Files.size(p) > 65536L) {
                  report.entry(p, "INVALID", 0, "file too large (limit 65536 bytes)");
                  report.invalid++;
                  continue;
               }

               fileModified = Files.getLastModifiedTime(p).toInstant().getEpochSecond();
               bytes = Files.readAllBytes(p);
            } catch (IOException var25) {
               report.entry(p, "INVALID", 0, "read failed: " + var25.getMessage());
               report.invalid++;
               continue;
            }

            String fileSha = sha256(bytes);
            String text = new String(bytes, StandardCharsets.UTF_8);
            List<TleLibrary.Parsed> parsed = new ArrayList<>();
            List<String> errors = new ArrayList<>();

            try {
               if (fileName.toLowerCase(Locale.ROOT).endsWith(".json")) {
                  parseOmmFile(text, parsed, errors);
               } else {
                  parseTleFile(text, parsed, errors);
               }
            } catch (RuntimeException var24) {
               errors.add("parse error: " + var24.getMessage());
            }

            for (String error : errors) {
               report.entry(p, "INVALID", 0, error);
               report.invalid++;
            }

            for (TleLibrary.Parsed c : parsed) {
               TleLibrary.Sidecar sc = sidecar.get(Integer.toString(c.id));
               if (sc == null) {
                  sc = sidecar.get(fileName);
               }

               String sourceLabel = sc != null && sc.source != null && !sc.source.isBlank() ? sc.source : "local file: " + fileName;
               long retrieved = sc != null && sc.retrievedAtUtc > 0L ? sc.retrievedAtUtc : (fileModified > 0L ? fileModified : now);
               TleLibrary.TleRecord candidate = new TleLibrary.TleRecord(
                  c.id, c.name, c.format, c.raw, c.dataSha256, fileSha, sourceLabel, c.orbit.epoch(), retrieved, now, fileName, c.orbit
               );
               this.applyCandidate(candidate, p, now, report);
            }
         }
      }

      return report;
   }

   private void applyCandidate(TleLibrary.TleRecord cand, Path file, long now, TleLibrary.ImportReport report) {
      TleLibrary.TleRecord existing = this.active.get(cand.id());
      if (existing == null) {
         if (this.active.size() >= 64) {
            report.entry(file, "INVALID", cand.id(), "active satellite limit 64 reached");
            report.invalid++;
         } else {
            TleLibrary.TleRecord kept = this.keepMetadata(cand);
            this.active.put(kept.id(), kept);
            report.accepted++;
            report.entry(file, "ACCEPTED", kept.id(), "name=" + kept.name() + " epochUtc=" + kept.epochUtc());
         }
      } else {
         if (cand.epochUtc() > existing.epochUtc()) {
            TleLibrary.TleRecord kept = new TleLibrary.TleRecord(
               cand.id(),
               cand.name(),
               cand.format(),
               cand.raw(),
               cand.dataSha256(),
               cand.sourceSha256(),
               cand.sourceLabel(),
               cand.epochUtc(),
               cand.retrievedAtUtc(),
               now,
               cand.fileName(),
               cand.orbit()
            );
            this.active.put(kept.id(), kept);
            report.updated++;
            report.entry(file, "UPDATED", kept.id(), "epochUtc=" + kept.epochUtc() + " replaces " + existing.epochUtc());
         } else if (cand.epochUtc() == existing.epochUtc()) {
            if (cand.dataSha256().equalsIgnoreCase(existing.dataSha256())) {
               report.duplicates++;
               report.entry(file, "DUPLICATE", cand.id(), "same epoch and data; existing record kept");
            } else {
               report.conflicts++;
               report.entry(file, "CONFLICT", cand.id(), "same epoch but different data; existing record kept");
            }
         } else {
            report.older++;
            report.entry(file, "OLDER", cand.id(), "epochUtc=" + cand.epochUtc() + " is older than active " + existing.epochUtc() + "; ignored");
         }
      }
   }

   private TleLibrary.TleRecord keepMetadata(TleLibrary.TleRecord cand) {
      return cand;
   }

   private Map<String, TleLibrary.Sidecar> loadSidecar() {
      Map<String, TleLibrary.Sidecar> map = new HashMap<>();
      Path p = this.dir.resolve("sources.json");
      if (!Files.isRegularFile(p)) {
         return map;
      } else {
         try {
            if (Files.size(p) > 65536L) {
               LOG.warn("Ignoring oversized sources.json");
               return map;
            }

            JsonElement root = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) {
               return map;
            }

            for (java.util.Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
               JsonElement v = e.getValue();
               String source = null;
               long retrieved = 0L;
               if (v.isJsonPrimitive()) {
                  source = v.getAsString();
               } else if (v.isJsonObject()) {
                  JsonObject o = v.getAsJsonObject();
                  if (o.has("source") && o.get("source").isJsonPrimitive()) {
                     source = o.get("source").getAsString();
                  } else if (o.has("sourceLabel") && o.get("sourceLabel").isJsonPrimitive()) {
                     source = o.get("sourceLabel").getAsString();
                  }

                  if (o.has("retrievedAt") && o.get("retrievedAt").isJsonPrimitive()) {
                     retrieved = parseIsoSeconds(o.get("retrievedAt").getAsString());
                  }
               }

               if (source != null) {
                  map.put(e.getKey(), new TleLibrary.Sidecar(clean(source, 160), retrieved));
               }
            }
         } catch (RuntimeException | IOException var11) {
            LOG.warn("Could not read optional sources.json: {}", var11.toString());
         }

         return map;
      }
   }

   private static long parseIsoSeconds(String text) {
      try {
         return Instant.parse(text).getEpochSecond();
      } catch (DateTimeParseException var4) {
         try {
            return OffsetDateTime.parse(text).toInstant().getEpochSecond();
         } catch (DateTimeParseException var3) {
            return 0L;
         }
      }
   }

   private static void parseTleFile(String text, List<TleLibrary.Parsed> out, List<String> errors) {
      String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
      String[] lines = normalized.split("\n", -1);
      int i = 0;

      while (true) {
         label69: {
            if (i < lines.length) {
               String l1 = lines[i].stripTrailing();
               if (!l1.startsWith("1 ")) {
                  if (l1.startsWith("2 ")) {
                     errors.add("orphan TLE line 2 at line " + (i + 1));
                  }
                  break label69;
               }

               if (i + 1 < lines.length) {
                  String l2 = lines[i + 1].stripTrailing();
                  if (!l2.startsWith("2 ")) {
                     errors.add("missing TLE line 2 after line " + (i + 1));
                     i++;
                  } else if (l1.length() == 69 && l2.length() == 69) {
                     try {
                        int id = Integer.parseInt(l1.substring(2, 7));
                        if (id <= 0) {
                           throw new IllegalArgumentException("invalid NORAD id");
                        }

                        Orbit orbit = new Orbit(l1, l2, id);
                        if (!Double.isFinite(orbit.epoch())) {
                           throw new IllegalArgumentException("invalid epoch");
                        }

                        String name = null;
                        if (i > 0) {
                           String prev = lines[i - 1].strip();
                           if (!prev.isEmpty() && !prev.startsWith("#") && !prev.startsWith("1 ") && !prev.startsWith("2 ")) {
                              if (prev.startsWith("0 ")) {
                                 prev = prev.substring(2);
                              }

                              name = clean(prev, 64);
                           }
                        }

                        if (name == null || name.isEmpty()) {
                           name = "NORAD " + id;
                        }

                        String raw = l1 + "\n" + l2;
                        out.add(new TleLibrary.Parsed(id, name, "TLE", raw, sha256(raw), orbit));
                        i++;
                     } catch (RuntimeException var12) {
                        errors.add("invalid TLE at line " + (i + 1) + ": " + var12.getMessage());
                        i++;
                     }
                  } else {
                     errors.add("bad TLE line length at line " + (i + 1) + " (need 69, got " + l1.length() + "/" + l2.length() + ")");
                     i++;
                  }
                  break label69;
               }

               errors.add("TLE line 1 without line 2 at line " + (i + 1));
            }

            return;
         }

         i++;
      }
   }

   private static void parseOmmFile(String text, List<TleLibrary.Parsed> out, List<String> errors) {
      JsonElement root = JsonParser.parseString(text);
      if (root.isJsonArray()) {
         JsonArray arr = root.getAsJsonArray();
         if (arr.isEmpty()) {
            errors.add("empty OMM JSON array");
            return;
         }

         for (int i = 0; i < arr.size(); i++) {
            parseOneOmm(arr.get(i), i, out, errors);
         }
      } else if (root.isJsonObject()) {
         parseOneOmm(root, 0, out, errors);
      } else {
         errors.add("OMM JSON must be an object or array");
      }
   }

   private static void parseOneOmm(JsonElement el, int index, List<TleLibrary.Parsed> out, List<String> errors) {
      try {
         if (!el.isJsonObject()) {
            throw new IllegalArgumentException("not a JSON object");
         }

         JsonObject o = el.getAsJsonObject();
         int id = intField(o, "NORAD_CAT_ID");
         String name = string(o, "OBJECT_NAME", "NORAD " + id);
         name = sanitizeName(name, id);
         Instant epoch = LocalDateTime.parse(string(o, "EPOCH", "").replaceFirst("Z$", "")).toInstant(ZoneOffset.UTC);
         Orbit orbit = parseOmm(o, id);
         String raw = o.toString();
         out.add(new TleLibrary.Parsed(id, name, "OMM", raw, sha256(raw), orbit));
      } catch (RuntimeException var10) {
         errors.add("OMM record " + (index + 1) + ": " + var10.getMessage());
      }
   }

   private static Orbit parseOmm(JsonObject o, int id) {
      Instant epoch;
      try {
         epoch = LocalDateTime.parse(string(o, "EPOCH", "").replaceFirst("Z$", "")).toInstant(ZoneOffset.UTC);
      } catch (RuntimeException var4) {
         throw new IllegalArgumentException("bad OMM EPOCH");
      }

      return Orbit.omm(
         id,
         epoch,
         number(o, "MEAN_MOTION"),
         number(o, "ECCENTRICITY"),
         number(o, "INCLINATION"),
         number(o, "RA_OF_ASC_NODE"),
         number(o, "ARG_OF_PERICENTER"),
         number(o, "MEAN_ANOMALY"),
         number(o, "BSTAR"),
         number(o, "MEAN_MOTION_DOT"),
         number(o, "MEAN_MOTION_DDOT")
      );
   }

   private static double number(JsonObject o, String key) {
      JsonElement el = o.get(key);
      if (el != null && el.isJsonPrimitive()) {
         double v = el.getAsDouble();
         if (!Double.isFinite(v)) {
            throw new IllegalArgumentException("non-finite OMM field " + key);
         } else {
            return v;
         }
      } else {
         throw new IllegalArgumentException("missing OMM field " + key);
      }
   }

   private static int intField(JsonObject o, String key) {
      JsonElement el = o.get(key);
      if (el != null && el.isJsonPrimitive()) {
         int v = el.getAsInt();
         if (v <= 0) {
            throw new IllegalArgumentException("invalid OMM id");
         } else {
            return v;
         }
      } else {
         throw new IllegalArgumentException("missing OMM field " + key);
      }
   }

   private static String string(JsonObject o, String key, String def) {
      JsonElement el = o.get(key);
      return el != null && el.isJsonPrimitive() ? el.getAsString() : def;
   }

   private static String sanitizeName(String name, int id) {
      String s = clean(name == null ? "" : name, 64);
      return s.isEmpty() ? "NORAD " + id : s;
   }

   private static String clean(String s, int max) {
      StringBuilder b = new StringBuilder();

      for (int i = 0; i < s.length() && b.length() < max; i++) {
         char c = s.charAt(i);
         if (!Character.isISOControl(c)) {
            b.append(c);
         }
      }

      return b.toString().trim();
   }

   private static boolean isCandidateName(Path p) {
      String n = p.getFileName().toString();
      if (!n.startsWith(".") && !n.equalsIgnoreCase("sources.json")) {
         String lower = n.toLowerCase(Locale.ROOT);
         return lower.endsWith(".tle") || lower.endsWith(".txt") || lower.endsWith(".json");
      } else {
         return false;
      }
   }

   private static boolean safeFileName(String n) {
      if (n != null && !n.isEmpty() && n.length() <= 128 && !n.contains("/") && !n.contains("\\") && !n.contains("..")) {
         String lower = n.toLowerCase(Locale.ROOT);
         return lower.endsWith(".tle") || lower.endsWith(".txt") || lower.endsWith(".json");
      } else {
         return false;
      }
   }

   static String sha256(String text) {
      return sha256(text.getBytes(StandardCharsets.UTF_8));
   }

   static String sha256(byte[] bytes) {
      try {
         byte[] d = MessageDigest.getInstance("SHA-256").digest(bytes);
         StringBuilder b = new StringBuilder(d.length * 2);

         for (byte x : d) {
            b.append(String.format(Locale.ROOT, "%02x", x & 255));
         }

         return b.toString();
      } catch (Exception var7) {
         throw new IllegalStateException(var7);
      }
   }

   static final class ImportReport {
      int files;
      int accepted;
      int updated;
      int duplicates;
      int older;
      int conflicts;
      int invalid;
      int active;
      final List<TleLibrary.ImportReport.Entry> entries = new ArrayList<>();

      void entry(Path file, String status, int id, String message) {
         this.entries.add(new TleLibrary.ImportReport.Entry(file == null ? "-" : file.getFileName().toString(), status, id, message == null ? "" : message));
      }

      int active() {
         return this.active;
      }

      record Entry(String file, String status, int id, String message) {
      }
   }

   private record Parsed(int id, String name, String format, String raw, String dataSha256, Orbit orbit) {
   }

   private record Sidecar(String source, long retrievedAtUtc) {
   }

   record TleRecord(
      int id,
      String name,
      String format,
      String raw,
      String dataSha256,
      String sourceSha256,
      String sourceLabel,
      long epochUtc,
      long retrievedAtUtc,
      long importedAtUtc,
      String fileName,
      Orbit orbit
   ) {
      boolean fresh(long now) {
         return this.orbit.fresh(now);
      }

      long ageSeconds(long now) {
         return now - this.epochUtc;
      }

      String status(long now) {
         if (this.epochUtc - now > 86400L) {
            return "FUTURE_EPOCH";
         } else if (now - this.epochUtc > 604800L) {
            return "EXPIRED";
         } else {
            return this.orbit.fresh(now) ? "CURRENT" : "INVALID_TIME";
         }
      }
   }
}
