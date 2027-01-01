package radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Persistent operator QSO logbook: merge windows, RST reports, statistics, CSV export and JSON persistence. */
public final class QsoLog {
    public static final int MAX_ENTRIES = 5000;
    public static final int MIN_PAGE_SIZE = 3, MAX_PAGE_SIZE = 50;
    public static final long MERGE_WINDOW_MS = 10 * 60_000L; // 10 minutes: same peer + nearby frequency + same mode = one QSO

    public static final class Entry {
        public long utcMs;
        public String peerCall, peerId;
        public long hz;
        public String mode, report, path, note;
        public double signalDbm, distKm;
        public int count;

        public Entry(long utcMs, String peerCall, String peerId, long hz, String mode, String report, String path, double distKm, String note, double signalDbm) {
            this.utcMs = utcMs; this.peerCall = peerCall == null ? "" : peerCall; this.peerId = peerId == null ? "" : peerId;
            this.hz = hz; this.mode = mode == null ? "" : mode; this.report = report == null ? "" : report;
            this.path = path == null ? "" : path; this.note = note == null ? "" : note; this.signalDbm = signalDbm;
            this.distKm = Math.max(0, Math.round(distKm * 10.0) / 10.0); this.count = 1;
        }

        public String timeText() {
            return DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT).withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(utcMs));
        }
    }

    public static final class Book {
        public final List<Entry> entries = new ArrayList<>();
    }

    public record Stats(int entries, int uniquePeers, int emeCount, int satCount, int ft8Count, double totalDistanceKm) {}

    /** Inserts or merges a QSO; returns true if a brand-new row was appended. */
    public static boolean add(Book book, Entry e) {
        for (int i = book.entries.size() - 1; i >= Math.max(0, book.entries.size() - 15); i--) {
            Entry o = book.entries.get(i);
            boolean samePeer = !e.peerId.isEmpty() ? e.peerId.equals(o.peerId) : (e.peerCall.equals(o.peerCall) && o.peerId.isEmpty());
            if (samePeer && Math.abs(o.hz - e.hz) <= 100_000L && o.mode.equals(e.mode) && Math.abs(e.utcMs - o.utcMs) <= MERGE_WINDOW_MS) {
                o.utcMs = Math.max(o.utcMs, e.utcMs);
                o.count++;
                if (e.signalDbm > o.signalDbm) { o.signalDbm = e.signalDbm; o.report = e.report; }
                if (e.distKm > 0) o.distKm = e.distKm;
                if (e.note != null && !e.note.isBlank() && e.note.startsWith("月面")) o.note = e.note;
                book.entries.remove(i);
                book.entries.add(o);
                return false;
            }
        }
        book.entries.add(e);
        while (book.entries.size() > MAX_ENTRIES) book.entries.remove(0);
        return true;
    }

    public static Stats stats(Book book) {
        Set<String> peers = new HashSet<>();
        int eme = 0, sat = 0, ft8 = 0;
        double dist = 0;
        for (Entry e : book.entries) {
            if (!e.peerId.isEmpty() && !e.path.contains("自听")) peers.add(e.peerId);
            if (e.path.contains("月面")) eme++;
            if (e.path.contains("卫星")) sat++;
            if (e.mode.equals("FT8")) ft8++;
            dist += e.distKm;
        }
        return new Stats(book.entries.size(), peers.size(), eme, sat, ft8, Math.round(dist * 10.0) / 10.0);
    }

    /** Realistic RST / digital signal report from received signal power and SNR. */
    public static String report(double signalDbm, double snrDb, String mode, long hz) {
        if ("FT8".equals(mode)) return Integer.toString(Math.clamp(TxQuality.ft8ReportDb(snrDb), -50, 49));
        double ref = Instrument.reference(hz);
        int s = (int) Math.round(9.0 + (signalDbm - ref) / 6.0);
        s = Math.clamp(s, 1, 9);
        int r = snrDb >= 13 ? 5 : snrDb >= 6 ? 4 : snrDb >= 0 ? 3 : snrDb >= -8 ? 2 : 1;
        return "" + r + s + ("CW".equals(mode) ? "8" : "");
    }

    public static String pathLabel(String kind, boolean relay) {
        if (relay) return "中继";
        if (kind == null) return "直达";
        return switch (kind) {
            case "satellite" -> "卫星转发";
            case "eme" -> "月面反射";
            case "sky", "sky_2", "sky_3", "sky_e", "scatter" -> "电离层天波";
            case "meteor" -> "流星余迹";
            case "surface" -> "地波";
            case "obstructed" -> "受遮挡";
            default -> "直达";
        };
    }

    public static int pageCount(int total, int pageSize) {
        int ps = Math.max(1, pageSize);
        return total <= 0 ? 1 : (total + ps - 1) / ps;
    }

    public static int clampPage(int page, int total, int pageSize) {
        return Math.clamp(page, 0, pageCount(total, pageSize) - 1);
    }

    /** Newest-first page slice; page 0 is the most recent entries. */
    public static List<Entry> page(Book book, int page, int pageSize) {
        int ps = Math.clamp(pageSize, MIN_PAGE_SIZE, MAX_PAGE_SIZE);
        int p = clampPage(page, book.entries.size(), ps);
        int end = book.entries.size() - p * ps;
        int start = Math.max(0, end - ps);
        List<Entry> out = new ArrayList<>();
        for (int i = end - 1; i >= start; i--) out.add(book.entries.get(i));
        return out;
    }

    /** Prevent spreadsheet formula injection while keeping ordinary numeric cells numeric. */
    static String csvSafe(String s) {
        if (s == null || s.isEmpty()) return s == null ? "" : s;
        char c = s.charAt(0);
        if (c == '\t' || c == '\r') return "'" + s;
        if (c == '=' || c == '+' || c == '-' || c == '@') {
            if (s.matches("-?\\d+(\\.\\d+)?")) return s;
            return "'" + s;
        }
        return s;
    }

    private static String csvCell(String s) {
        String safe = csvSafe(s);
        if (safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0 || safe.indexOf('\n') >= 0 || safe.indexOf('\r') >= 0)
            return '"' + safe.replace("\"", "\"\"") + '"';
        return safe;
    }

    public static String toCsv(Book book) {
        StringBuilder sb = new StringBuilder("﻿UTC时间,对方呼号,频率(MHz),模式,信号报告,路径,距离(km),合并次数,备注\n");
        for (int i = book.entries.size() - 1; i >= 0; i--) {
            Entry e = book.entries.get(i);
            String utc = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(e.utcMs));
            sb.append(csvCell(utc)).append(',').append(csvCell(e.peerCall)).append(',')
              .append(String.format(Locale.ROOT, "%.6f", e.hz / 1e6)).append(',')
              .append(csvCell(e.mode)).append(',').append(csvCell(e.report)).append(',')
              .append(csvCell(e.path)).append(',').append(String.format(Locale.ROOT, "%.1f", e.distKm)).append(',')
              .append(e.count).append(',').append(csvCell(e.note)).append('\n');
        }
        return sb.toString();
    }

    /** Pure builder for the paged QSO wire payload; enforces a strict budget below Packets.State's 16,384-character cap. */
    public static String pageJson(Book book, int page, int pageSize, String notice) {
        int ps = Math.clamp(pageSize, MIN_PAGE_SIZE, MAX_PAGE_SIZE);
        Stats st = stats(book);
        int actualPage = clampPage(page, book.entries.size(), ps);
        List<Entry> rows = page(book, actualPage, ps);
        JsonArray arr = new JsonArray();
        int budget = 0;
        for (Entry e : rows) {
            JsonObject o = new JsonObject();
            String note = e.note != null && e.note.length() > 80 ? e.note.substring(0, 80) : e.note;
            o.addProperty("time", e.timeText()); o.addProperty("peer", e.peerCall); o.addProperty("mhz", String.format(Locale.ROOT, "%.4f", e.hz / 1e6));
            o.addProperty("mode", e.mode); o.addProperty("report", e.report); o.addProperty("path", e.path);
            o.addProperty("dist", String.format(Locale.ROOT, "%.1f", e.distKm)); o.addProperty("count", e.count); o.addProperty("note", note == null ? "" : note);
            String encoded = o.toString();
            if (budget + encoded.length() > 14500) break;
            budget += encoded.length() + 1;
            arr.add(o);
        }
        JsonObject out = new JsonObject(); out.add("entries", arr);
        out.addProperty("page", actualPage); out.addProperty("pages", pageCount(book.entries.size(), ps)); out.addProperty("total", book.entries.size());
        JsonObject so = new JsonObject();
        so.addProperty("count", st.entries()); so.addProperty("peers", st.uniquePeers()); so.addProperty("eme", st.emeCount()); so.addProperty("sat", st.satCount()); so.addProperty("ft8", st.ft8Count()); so.addProperty("dist", st.totalDistanceKm());
        out.add("stats", so); out.addProperty("notice", notice == null ? "" : notice);
        String json = out.toString();
        if (json.length() > 16000) { out.addProperty("notice", ""); out.add("entries", new JsonArray()); json = out.toString(); }
        return json;
    }

    public static String toJson(Map<UUID, Book> books) {
        JsonObject root = new JsonObject();
        for (var e : books.entrySet()) {
            JsonArray arr = new JsonArray();
            for (Entry q : e.getValue().entries) {
                JsonObject o = new JsonObject();
                o.addProperty("t", q.utcMs); o.addProperty("pc", q.peerCall); o.addProperty("pi", q.peerId);
                o.addProperty("hz", q.hz); o.addProperty("m", q.mode); o.addProperty("r", q.report);
                o.addProperty("p", q.path); o.addProperty("d", q.distKm); o.addProperty("n", q.note);
                o.addProperty("sig", q.signalDbm); o.addProperty("c", q.count);
                arr.add(o);
            }
            root.add(e.getKey().toString(), arr);
        }
        return root.toString();
    }

    public static Map<UUID, Book> fromJson(String json) {
        Map<UUID, Book> out = new HashMap<>();
        if (json == null || json.isBlank()) return out;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                try {
                    UUID id = UUID.fromString(e.getKey());
                    Book b = new Book();
                    if (e.getValue().isJsonArray()) {
                        for (JsonElement el : e.getValue().getAsJsonArray()) {
                            try {
                                if (!el.isJsonObject()) continue;
                                JsonObject o = el.getAsJsonObject();
                                long t = num(o, "t", 0);
                                String pc = str(o, "pc", ""), pi = str(o, "pi", ""), m = str(o, "m", ""), r = str(o, "r", ""), p = str(o, "p", ""), n = str(o, "n", "");
                                long hz = num(o, "hz", 0); double d = dbl(o, "d", 0), sig = dbl(o, "sig", -120);
                                if (!Double.isFinite(d) || !Double.isFinite(sig)) continue;
                                Entry q = new Entry(t, pc, pi, hz, m, r, p, d, n, sig);
                                int c = 1; try { c = o.has("c") ? o.get("c").getAsInt() : 1; } catch (Exception ignored) {}
                                q.count = Math.max(1, c);
                                b.entries.add(q);
                                while (b.entries.size() > MAX_ENTRIES) b.entries.remove(0);
                            } catch (Exception ignored) { /* skip only the malformed row */ }
                        }
                    }
                    out.put(id, b);
                } catch (Exception ignored) { /* skip only the malformed player entry */ }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static String str(JsonObject o, String k, String d) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : d; }
    private static long num(JsonObject o, String k, long d) { try { return o.get(k).getAsLong(); } catch (Exception e) { return d; } }
    private static double dbl(JsonObject o, String k, double d) { try { return o.get(k).getAsDouble(); } catch (Exception e) { return d; } }

    public static Map<UUID, Book> load(Path file) {
        try {
            if (Files.isRegularFile(file) && Files.size(file) < 64 * 1024 * 1024) return fromJson(Files.readString(file, StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
        return new HashMap<>();
    }

    public static void save(Path file, Map<UUID, Book> books) throws java.io.IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, toJson(books), StandardCharsets.UTF_8);
        try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
    }

    private QsoLog() {}
}
