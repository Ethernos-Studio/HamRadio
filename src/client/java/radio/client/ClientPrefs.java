package radio.client;

import java.io.Reader;
import java.nio.file.*;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Client-local panel preferences (remembered across closing the panel, worlds and restarts). */
final class ClientPrefs {
    static volatile boolean wideSpectrum, peakMeter;
    static volatile boolean showMoonMarker = true;
    static volatile int cwWpm = 15;
    private static boolean loaded;

    static synchronized void load() {
        if (loaded) return;
        loaded = true;
        try {
            Path file = path();
            if (!Files.isRegularFile(file)) return;
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(file)) { p.load(r); }
            wideSpectrum = Boolean.parseBoolean(p.getProperty("wideSpectrum", "false"));
            peakMeter = Boolean.parseBoolean(p.getProperty("peakMeter", "false"));
            showMoonMarker = Boolean.parseBoolean(p.getProperty("showMoonMarker", "true"));
            try { cwWpm = Math.clamp(Integer.parseInt(p.getProperty("cwWpm", "15")), 5, 40); } catch (NumberFormatException ignored) {}
        } catch (Exception ignored) {}
    }

    static void set(boolean wide, boolean peak) {
        wideSpectrum = wide; peakMeter = peak;
        save();
    }

    static void setMoonMarker(boolean show) {
        showMoonMarker = show;
        save();
    }

    static void setCwWpm(int wpm) {
        cwWpm = Math.clamp(wpm, 5, 40);
        save();
    }

    static synchronized void save() {
        try {
            Path file = path();
            Files.createDirectories(file.getParent());
            Properties p = new Properties();
            p.setProperty("wideSpectrum", Boolean.toString(wideSpectrum));
            p.setProperty("peakMeter", Boolean.toString(peakMeter));
            p.setProperty("showMoonMarker", Boolean.toString(showMoonMarker));
            p.setProperty("cwWpm", Integer.toString(cwWpm));
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (var w = Files.newBufferedWriter(tmp, java.nio.charset.StandardCharsets.ISO_8859_1)) { p.store(w, "HamRadio client UI preferences"); }
            try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } catch (Exception ignored) {}
    }

    private static Path path() { return FabricLoader.getInstance().getConfigDir().resolve("hamradio").resolve("client-ui.properties"); }
    private ClientPrefs() {}
}
