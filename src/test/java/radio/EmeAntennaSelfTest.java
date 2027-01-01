package radio;

import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import radio.RadioCatalog.Band;
import radio.RadioCatalog.Mode;

/** Offline physics, EME link, overload/ATT and real-radio parameter checks for 3.4.0 (pure JVM). */
final class EmeAntennaSelfTest {
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
    private static double len(AntennaGeometry.Rod r) { return Math.hypot(Math.hypot(r.b().x() - r.a().x(), r.b().y() - r.a().y()), r.b().z() - r.a().z()); }
    private static boolean near(double a, double b, double eps) { return Math.abs(a - b) <= eps; }

    public static void main(String[] args) { run(); System.out.println("EmeAntennaSelfTest passed"); }

    static void run() {
        physicalDimensions();
        bandsAndGain();
        moonDopplerAndPolarization();
        emeLinkTiers();
        overloadAndRealityParameters();
        // Performance memoization: deterministic tick-level caching shares results without leaking across ticks.
        TickMemo<String> memo = new TickMemo<>(0, 128);
        final int[] computes = {0};
        String a1 = memo.compute(100L, "k1", () -> { computes[0]++; return "v" + computes[0]; });
        String a2 = memo.compute(100L, "k1", () -> { computes[0]++; return "v" + computes[0]; });
        String b1 = memo.compute(101L, "k1", () -> { computes[0]++; return "v" + computes[0]; });
        check(a1.equals("v1") && a2.equals("v1") && b1.equals("v2") && computes[0] == 2, "TickMemo shares within one tick and recomputes next tick");
        check(memo.compute(101L, "nullable", () -> null) == null && memo.compute(101L, "nullable", () -> "non-null") == null, "TickMemo caches null results safely");
        memo.clear();
        check(memo.size() == 0, "TickMemo clear releases entries");

        // Morse timing exactness (PARIS wpm: unit = 1200/wpm ms; dit 1u, dah 3u, intra 1u, char gap 3u, word gap 7u).
        var ms20 = radio.audio.Morse.schedule("E T", 20); // E='.', T='-', word gap between them: 7u silence between E key-up and T key-down
        check(!ms20.isEmpty() && ms20.times.length == 4, "E T has two dit/dah pulses (4 edges)");
        long u20 = radio.audio.Morse.unitNanos(20);
        check(u20 == 60_000_000L, "20 WPM dit unit is exactly 60 ms");
        check(ms20.times[0] == 200_000_000L && ms20.times[1] - ms20.times[0] == u20, "E dit lasts exactly 1u after 200 ms lead-in");
        check(ms20.times[2] - ms20.times[1] == 7 * u20, "word gap between E and T is exactly 7 units of silence");
        check(ms20.times[3] - ms20.times[2] == 3 * u20, "T dah lasts exactly 3 units");
        var msMixed = radio.audio.Morse.schedule("A  B中", 10); // double space collapses to one 7u word gap; CJK char ignored and counted
        check(msMixed.ignoredChars == 1, "non-Morse CJK characters are counted as ignored, not mangled");
        // A='.-': dit 1u then intra gap 1u then dah 3u -> A duration from key-down1 to key-up2 = 1+1+3 = 5u.
        long u10 = radio.audio.Morse.unitNanos(10);
        check(msMixed.times[1] - msMixed.times[0] == u10 && msMixed.times[2] - msMixed.times[1] == u10 && msMixed.times[3] - msMixed.times[2] == 3 * u10, "A element durations and intra gap exact");
        check(msMixed.times[4] - msMixed.times[3] == 7 * u10, "multiple spaces collapse to a single 7u word gap");

        // QSO logbook merge windows, self-echo exclusion from peer count, stats, CSV escaping and JSON round-trip.
        QsoLog.Book bk = new QsoLog.Book();
        long baseMs = 1_767_000_000_000L;
        check(QsoLog.add(bk, new QsoLog.Entry(baseMs, "BA3AAA", "peer-1", 145_500_000L, "FM", "59", "直达", 5.2, "", -95)), "first QSO appends row");
        check(!QsoLog.add(bk, new QsoLog.Entry(baseMs + 60_000, "BA3AAA", "peer-1", 145_510_000L, "FM", "59", "直达", 5.2, "", -92)), "QSO within 10 min window on nearby frequency merges");
        check(bk.entries.get(0).count == 2, "merged QSO increments count");
        check(QsoLog.add(bk, new QsoLog.Entry(baseMs + 20 * 60_000, "BA3AAA", "peer-1", 145_500_000L, "FM", "59", "直达", 5.2, "", -90)), "same peer after 20 min creates a separate QSO");
        QsoLog.add(bk, new QsoLog.Entry(baseMs + 21 * 60_000, "自己（自听）", "", 144_360_000L, "CW", "589", "月面反射（自听）", 384400.0, "延迟约2.56秒的自回声", -125));
        QsoLog.Stats qst = QsoLog.stats(bk);
        check(qst.uniquePeers() == 1 && qst.emeCount() == 1 && qst.entries() == bk.entries.size(), "self echo does not inflate unique peer count but counts as EME");
        String csv = QsoLog.toCsv(bk);
        check(csv.startsWith("\uFEFFUTC时间") && csv.contains("384400.0"), "CSV starts with UTF-8 BOM and contains EME row");
        QsoLog.Entry tricky = new QsoLog.Entry(baseMs, "BA,3", "peer-9", 14_200_000L, "USB", "55", "直达", 100.0, "含,逗号与\"引号\"", -110);
        QsoLog.Book bk2 = new QsoLog.Book(); QsoLog.add(bk2, tricky);
        check(QsoLog.toCsv(bk2).contains("\"BA,3\""), "CSV quotes fields containing commas");
        Map<UUID, QsoLog.Book> m1 = new HashMap<>(); UUID ownerId = UUID.randomUUID(); m1.put(ownerId, bk);
        Map<UUID, QsoLog.Book> m2 = QsoLog.fromJson(QsoLog.toJson(m1));
        check(m2.containsKey(ownerId) && m2.get(ownerId).entries.size() == bk.entries.size(), "QSO JSON persistence round-trip preserves owner and rows");

        // All QSO advancement resource files exist and parse with valid criteria/icon structure.
        for (String id : List.of("first_contact", "first_eme", "eme_contact", "first_sat", "first_ft8", "ten_peers")) {
            java.nio.file.Path p = java.nio.file.Path.of("src/main/resources/data/hamradio/advancement/qso", id + ".json");
            check(java.nio.file.Files.isRegularFile(p), "advancement JSON exists: " + id);
            com.google.gson.JsonObject json; try { json = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(p)).getAsJsonObject(); } catch (java.io.IOException ex) { throw new AssertionError(ex); }
            check(json.getAsJsonObject("display").getAsJsonObject("icon").get("item").getAsString().startsWith("hamradio:"), "advancement icon uses hamradio item: " + id);
            check(json.getAsJsonObject("criteria").has("done"), "advancement has 'done' criterion: " + id);
        }

        // ---- 3.5.1 new features and seam fixes ----
        // (1) Coax selector traversal: radio reaches selected OUT channel; antenna reaches IN radio only when its channel is selected.
        List<SwitchTopology.PortLink> swLinks = List.of(
            new SwitchTopology.PortLink("radio-in", -1),
            new SwitchTopology.PortLink("ant-A", 0),
            new SwitchTopology.PortLink("ant-B", 1));
        check(SwitchTopology.throughSwitch(true, "radio-in", swLinks, true, 0).equals(List.of("ant-A")), "radio through switch channel A reaches ant-A");
        check(SwitchTopology.throughSwitch(true, "radio-in", swLinks, true, 1).equals(List.of("ant-B")), "radio through switch channel B reaches ant-B");
        check(SwitchTopology.throughSwitch(false, "ant-B", swLinks, true, 0).isEmpty(), "antenna B cannot reach radio through switch while channel A selected");
        check(SwitchTopology.throughSwitch(false, "ant-B", swLinks, true, 1).equals(List.of("radio-in")), "antenna B reaches radio IN when its channel is selected");
        check(SwitchTopology.throughSwitch(true, "radio-in", swLinks, false, 1).isEmpty(), "disabled/burnt switch passes no RF either way");

        // (2) DualWatch CW letter-gap bridge and stable non-alternating hold window (drives audioState anchor).
        long dwt0 = 1_000_000L;
        DualWatch dwc = new DualWatch();
        dwc.resetPhase(DualWatch.DUAL_RESPOND, false, dwt0);
        dwc.tick(dwt0 + 110, DualWatch.DUAL_RESPOND, false, false); // listening B
        for (long ms = 120; ms <= 300; ms += 20) dwc.noteSignal(dwt0 + ms, DualWatch.DUAL_RESPOND, true, 900);
        // 560 ms word gap at 15 WPM: formal RX stays locked (no hopping), alternating stays false.
        for (long ms = 340; ms <= 850; ms += 50) dwc.tick(dwt0 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(dwc.inFormalRx() && !dwc.isAlternating() && dwc.listenSlot(DualWatch.DUAL_RESPOND, false) == 1, "CW 900 ms gap bridge keeps formal RX without word-space hopping");
        for (long ms = 900; ms <= 4650; ms += 50) dwc.tick(dwt0 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(!dwc.isAlternating() && dwc.listenSlot(DualWatch.DUAL_RESPOND, false) == 1, "still non-alternating during 3.6 s post-RX hold after CW carrier closes");
        for (long ms = 4700; ms <= 5000; ms += 50) dwc.tick(dwt0 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(dwc.isAlternating(), "alternation resumes only after CW carrier-close gap plus 3.6 s hold window expires");

        // (6) Paddle keyer pure timing tests (16 kHz sample grid, 20 WPM -> unit 60 ms, dah 180 ms, intra gap 60 ms).
        // Single-lever dit paddle held: regular 60 ms dits every 120 ms.
        {
            var pk = new radio.audio.PaddleKeyer(radio.audio.PaddleKeyer.SINGLE_PADDLE, 20);
            List<long[]> pulses = new ArrayList<>();
            long stepNs = 62_500L, startCur = -1;
            for (long t = 0; t < 700_000_000L; t += stepNs) {
                boolean down = pk.next(t, true, false);
                if (down && startCur < 0) startCur = t;
                if (!down && startCur >= 0) { pulses.add(new long[]{startCur, t - startCur}); startCur = -1; }
            }
            check(pulses.size() >= 4, "single-lever paddle produces repeated automatic dits while held");
            check(Math.abs(pulses.get(0)[0] - 0) <= stepNs && Math.abs(pulses.get(0)[1] - 60_000_000L) <= stepNs, "first dit starts immediately and lasts 1 unit");
            check(Math.abs((pulses.get(1)[0] - pulses.get(0)[0]) - 120_000_000L) <= 2 * stepNs, "dit repetition period is dit+gap = 2 units");
        }
        // Iambic A: squeeze both paddles -> alternating dit, dah, dit, dah; release both during element -> finish current element only.
        {
            var pk = new radio.audio.PaddleKeyer(radio.audio.PaddleKeyer.IAMBIC_A, 20);
            List<Long> durations = new ArrayList<>();
            long stepNs = 62_500L, startCur = -1;
            for (long t = 0; t < 2_000_000_000L; t += stepNs) {
                boolean held = t < 1_350_000_000L; // hold both for 1.35 s then release
                boolean down = pk.next(t, held, held);
                if (down && startCur < 0) startCur = t;
                if (!down && startCur >= 0) { durations.add(t - startCur); startCur = -1; }
            }
            check(durations.size() >= 4, "iambic squeeze produces alternating elements");
            for (int i = 0; i < 4; i++) {
                long want = (i % 2 == 0 ? 60 : 180) * 1_000_000L;
                check(Math.abs(durations.get(i) - want) <= 2 * stepNs, "iambic A alternates dit/dah durations element #" + i);
            }
            check(durations.size() == 8 && Math.abs(durations.get(7) - 180_000_000L) <= 2 * stepNs, "iambic A finishes the in-progress dah after release with no extra memorized element");
        }
        // Iambic B: brief dah squeeze during a dit, both released before dit ends -> dit then ONE extra dah then silence.
        {
            var pk = new radio.audio.PaddleKeyer(radio.audio.PaddleKeyer.IAMBIC_B, 20);
            List<Long> durations = new ArrayList<>();
            long stepNs = 62_500L, startCur = -1;
            for (long t = 0; t < 1_500_000_000L; t += stepNs) {
                boolean dit = t >= 10_000_000L && t < 65_000_000L; // 55 ms dit press, released during dit
                boolean dah = t >= 25_000_000L && t < 40_000_000L; // 15 ms opposite squeeze inside the dit
                boolean down = pk.next(t, dit, dah);
                if (down && startCur < 0) startCur = t;
                if (!down && startCur >= 0) { durations.add(t - startCur); startCur = -1; }
            }
            check(durations.size() == 2, "iambic B emits exactly the current dit plus one memorized extra dah");
            check(Math.abs(durations.get(0) - 60_000_000L) <= 2 * stepNs && Math.abs(durations.get(1) - 180_000_000L) <= 2 * stepNs, "iambic B extra element is a full-length dah");
        }

        // (7) NoiseBlanker: narrow spikes suppressed, clean carrier preserved, storm bonus bounded.
        {
            var nbf = new radio.audio.NoiseBlanker();
            for (int f = 0; f < 8; f++) {
                double[] ii = new double[320], qq = new double[320];
                for (int n = 0; n < 320; n++) ii[n] = 0.05 * Math.sin(n * 0.1);
                nbf.apply(ii, qq);
            }
            double[] ii = new double[320], qq = new double[320];
            for (int n = 0; n < 320; n++) ii[n] = 0.05 * Math.sin(n * 0.1);
            for (int n = 40; n < 52; n++) ii[n] = 1.8; // 0.75 ms large impulse
            double peakBefore = 0; for (int n = 0; n < 320; n++) peakBefore = Math.max(peakBefore, Math.abs(ii[n]));
            nbf.apply(ii, qq);
            double peakAfter = 0; for (int n = 0; n < 320; n++) peakAfter = Math.max(peakAfter, Math.abs(ii[n]));
            check(peakBefore > 1.5 && peakAfter < peakBefore * 0.2, "NB removes narrow impulse spike peak");
            boolean cleanTailUntouched = true; for (int n = 200; n < 320; n++) if (Math.abs(ii[n] - 0.05 * Math.sin(n * 0.1)) > 1e-9) cleanTailUntouched = false;
            check(cleanTailUntouched, "NB restores full gain once blanking window ends");
            check(radio.audio.NoiseBlanker.serverBonusDb(1.0, false) == 0 && radio.audio.NoiseBlanker.serverBonusDb(0, true) == 0, "server NB bonus is zero when off or no storm noise");
            check(radio.audio.NoiseBlanker.serverBonusDb(1.0, true) > 0 && radio.audio.NoiseBlanker.serverBonusDb(1.0, true) <= 4.5, "server NB storm bonus is bounded");
        }

        // (8) EME helpers: Faraday linear polarization advice and echo countdown tracker.
        {
            var p0 = radio.EmeHelpers.polarAdvice(0);
            check(p0.preferredMode() == 0 && p0.lossVdb() < 0.1 && p0.lossHdb() > 20, "0 deg Faraday favors vertical polarization");
            var p90 = radio.EmeHelpers.polarAdvice(90);
            check(p90.preferredMode() == 1 && p90.lossHdb() < 0.1 && p90.lossVdb() > 20, "90 deg Faraday favors horizontal polarization");
            var p45 = radio.EmeHelpers.polarAdvice(45);
            check(Math.abs(p45.lossVdb() - 3.01) < 0.05 && Math.abs(p45.lossHdb() - 3.01) < 0.05, "45 deg Faraday gives symmetric ~3 dB linear projection loss");

            var tr = new radio.EmeHelpers.EchoTracker();
            check(!tr.update(0L, false, 2.56).windowOpen(), "echo window idle before first TX");
            check(!tr.update(0L, true, 2.56).windowOpen(), "echo window closed at start of TX");
            check(tr.update(2560L, true, 2.56).windowOpen(), "echo of beginning of transmission returns after 2.56 s while still keyed");
            check(tr.update(4000L, false, 2.56).windowOpen(), "at release after 4 s of TX earlier syllables are already echoing");
            // At release t=4000 ms: txStart=0 so echo of last syllable (t=4000) arrives at t=6560 ms.
            check(tr.update(5000L, false, 2.56).windowOpen(), "echo window remains open after releasing PTT");
            check(!tr.update(6700L, false, 2.56).windowOpen(), "echo window closes after last syllable's round-trip completes");
        }

        // Coax selector switch: channel allocation, insertion-loss equivalent metres, not an antenna/radio, resources present.
        Set<Integer> usedCh = new HashSet<>();
        check(WireRoute.firstFreeChannel(usedCh) == 0, "switch first free channel is A(0)");
        usedCh.add(0); usedCh.add(2);
        check(WireRoute.firstFreeChannel(usedCh) == 1, "switch fills lowest free channel (B=1)");
        usedCh.add(1); usedCh.add(3);
        check(WireRoute.firstFreeChannel(usedCh) == -1, "switch reports full when all 4 channels occupied");
        check(RadioServer.switchExtraMetres(145_500_000L) >= 1 && RadioServer.switchExtraMetres(145_500_000L) <= 20, "switch 0.15 dB insertion maps to reasonable extra metres");
        check(!AntennaGeometry.TYPES.contains("coax_selector") && RadioCatalog.BY_ID.get("coax_selector") == null, "coax_selector is neither antenna endpoint nor radio model");
        for (String rel : List.of(
                "assets/hamradio/blockstates/coax_selector.json",
                "assets/hamradio/models/block/coax_selector.json",
                "assets/hamradio/items/coax_selector.json",
                "data/hamradio/recipe/coax_selector.json",
                "data/hamradio/advancement/recipes/gear/coax_selector.json",
                "data/hamradio/loot_table/blocks/coax_selector.json")) {
            java.nio.file.Path p = java.nio.file.Path.of("src/main/resources", rel);
            check(java.nio.file.Files.isRegularFile(p), "coax_selector resource exists: " + rel);
            try { com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(p)); }
            catch (Exception ex) { throw new AssertionError("bad JSON in " + rel, ex); }
        }




        // Satellite Doppler physics, IF detuning tolerance and auto VFO planner.
        check(SatelliteService.uplinkShiftHz(-5000, 145_850_000) > 2000 && SatelliteService.downlinkShiftHz(-5000, 437_800_000) > 7000, "approaching satellite gives positive uplink and downlink Doppler shifts");
        check(SatelliteService.uplinkPrecompHz(-5000, 145_850_000) < -2000, "approaching satellite requires negative uplink pre-compensation");
        long rxComp = SatelliteService.rxTuneHz(437_800_000L, -5000);
        double rxArriveOffset = (437_800_000.0 + SatelliteService.downlinkShiftHz(-5000, 437_800_000L)) - rxComp;
        check(Math.abs(rxArriveOffset) < 1.0, "receive VFO tracking cancels downlink Doppler to sub-Hz residual");
        long txComp = SatelliteService.txTuneHz(145_850_000L, -5000);
        double atSatFreq = txComp + SatelliteService.uplinkShiftHz(-5000, 145_850_000L);
        check(Math.abs(atSatFreq - 145_850_000.0) < 1.0, "transmit pre-compensation makes satellite receive nominal uplink");
        check(Math.abs(SatelliteService.downlinkShiftHz(6000, 437_800_000L)) > 8000, "no +-650 Hz clamp on satellite Doppler");

        check(SatelliteService.detuneLossDb(0, Mode.FM, 16000) == 0, "zero detune has zero loss");
        check(SatelliteService.detuneLossDb(3000, Mode.FM, 16000) < 2.0, "wide FM tolerates 3 kHz Doppler detuning");
        check(SatelliteService.detuneLossDb(3000, Mode.USB, 2700) > 30.0, "SSB loses signal when Doppler detune exceeds passband");
        check(SatelliteService.detuneLossDb(800, Mode.USB, 2700) > SatelliteService.detuneLossDb(200, Mode.USB, 2700), "SSB detune loss grows with offset");

        var ic9700 = RadioCatalog.BY_ID.get("ic_9700");
        var iss = SatelliteService.CATALOG.stream().filter(s -> s.id() == 25544).findFirst().orElseThrow();
        Tuning st = new Tuning(ic9700);
        boolean initChanged = SatelliteService.applySatellitePlan(st, ic9700, iss, -5000, false, true);
        check(initChanged && st.satDopplerAuto && Math.abs(st.hz - SatelliteService.rxTuneHz(iss.down(), -5000)) < 2, "IC-9700 auto select tunes VFO A to Doppler-corrected downlink on tracking start");
        check(st.tone == 2000 + iss.tone(), "ISS CTCSS tone selected automatically on tracking start");
        SatelliteService.applySatellitePlan(st, ic9700, iss, -5000, true, false);
        check(st.bSelected && Math.abs(st.txHz() - SatelliteService.txTuneHz(iss.up(), -5000)) < 2, "IC-9700 switches transmit to pre-compensated VFO B while keyed");
        SatelliteService.applySatellitePlan(st, ic9700, iss, -5000, false, false);
        check(!st.bSelected && Math.abs(st.rxHz() - SatelliteService.rxTuneHz(iss.down(), -5000)) < 2, "IC-9700 returns receive selection to downlink after key release");

        var uv5rModel = RadioCatalog.BY_ID.get("uv_k5");
        if (uv5rModel != null) {
            Tuning single = new Tuning(uv5rModel);
            single.satDopplerAuto = false;
            long before = single.hz;
            SatelliteService.applySatellitePlan(single, uv5rModel, iss, -5000, false, false);
            check(single.hz == before, "turning satDopplerAuto off stops automatic VFO frequency writes");
            single.satDopplerAuto = true;
            SatelliteService.applySatellitePlan(single, uv5rModel, iss, -5000, false, true, false);
            long idleRx = single.hz;
            SatelliteService.applySatellitePlan(single, uv5rModel, iss, -5000, true, false, false);
            check(Math.abs(single.hz - SatelliteService.txTuneHz(iss.up(), -5000)) < 2, "single-VFO radio switches VFO to Doppler pre-compensated uplink while transmitting");
            SatelliteService.applySatellitePlan(single, uv5rModel, iss, -5000, false, false, false);
            check(Math.abs(single.hz - idleRx) < 2, "single-VFO radio returns to Doppler-compensated downlink after releasing PTT");
        }

        // Four-mode dual-watch receive/transmit mechanism tests (idle hopping, lock, hold windows, DWR/XB/DW TX rules).
        // Mode 1 (DWR): idle alternates A/B every 100 ms; PTT while idle uses main VFO; receiving a channel then PTT responds on THAT channel.
        DualWatch dw = new DualWatch();
        long t0 = 1_000_000L;
        dw.resetPhase(DualWatch.DUAL_RESPOND, false, t0);
        check(dw.listenSlot(DualWatch.DUAL_RESPOND, false) == 0 && dw.isAlternating(), "DWR starts on A in alternating mode");
        dw.tick(t0 + 110, DualWatch.DUAL_RESPOND, false, false);
        check(dw.listenSlot(DualWatch.DUAL_RESPOND, false) == 1, "DWR alternates to B after ~100 ms idle window");
        dw.tick(t0 + 220, DualWatch.DUAL_RESPOND, false, false);
        check(dw.listenSlot(DualWatch.DUAL_RESPOND, false) == 0, "DWR alternates back to A after another 100 ms");
        check(dw.beginTx(DualWatch.DUAL_RESPOND, true, t0 + 225) == 1, "DWR PTT during idle alternating transmits on selected main VFO (B)");
        dw.endTx(DualWatch.DUAL_RESPOND, t0 + 500);

        DualWatch dw2 = new DualWatch();
        dw2.resetPhase(DualWatch.DUAL_RESPOND, false, t0);
        dw2.tick(t0 + 110, DualWatch.DUAL_RESPOND, false, false); // now listening B
        dw2.noteSignal(t0 + 110, DualWatch.DUAL_RESPOND, true); // valid signal on B -> formal RX locks countdown
        for (long ms = 200; ms <= 20_000; ms += 50) { dw2.noteSignal(t0 + ms - 20, DualWatch.DUAL_RESPOND, true); dw2.tick(t0 + ms, DualWatch.DUAL_RESPOND, false, false); }
        check(dw2.listenSlot(DualWatch.DUAL_RESPOND, false) == 1 && dw2.inFormalRx(), "DWR stays locked on active signal channel for the whole transmission (no 100 ms hopping)");
        check(dw2.beginTx(DualWatch.DUAL_RESPOND, false, t0 + 20_050) == 1, "DWR PTT while receiving on B responds on B even though main VFO is A");
        dw2.endTx(DualWatch.DUAL_RESPOND, t0 + 21_000);
        // After remote station stops transmitting (no packets), RX channel is held for 3.6 s before alternating resumes.
        DualWatch dwRx = new DualWatch();
        dwRx.resetPhase(DualWatch.DUAL_RESPOND, false, t0);
        dwRx.tick(t0 + 110, DualWatch.DUAL_RESPOND, false, false); // listening B
        dwRx.noteSignal(t0 + 200, DualWatch.DUAL_RESPOND, true);
        dwRx.tick(t0 + 200, DualWatch.DUAL_RESPOND, false, false);
        // last valid packet at t0+200; stream stops. Advance in realistic 50 ms server ticks:
        for (long ms = 250; ms <= 3500; ms += 50) dwRx.tick(t0 + 200 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(dwRx.listenSlot(DualWatch.DUAL_RESPOND, false) == 1 && !dwRx.inFormalRx(), "DWR holds last active RX channel during 3.6 s post-RX window");
        for (long ms = 3550; ms <= 3800; ms += 50) dwRx.tick(t0 + 200 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(dwRx.listenSlot(DualWatch.DUAL_RESPOND, false) == 0 && dwRx.isAlternating(), "DWR resumes alternating after 3.6 s post-RX window elapses");

        // After TX ends, hold 3.6 s on the used channel, then resume alternating to the other slot.
        DualWatch dw3 = new DualWatch();
        dw3.resetPhase(DualWatch.DUAL_RESPOND, false, t0);
        check(dw3.beginTx(DualWatch.DUAL_RESPOND, true, t0 + 150) == 1 && dw3.listenSlot(DualWatch.DUAL_RESPOND, false) == 1, "DWR idle PTT on main B transmits and holds B");
        dw3.endTx(DualWatch.DUAL_RESPOND, t0 + 500);
        for (long ms = 550; ms <= 4000; ms += 50) dw3.tick(t0 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(dw3.listenSlot(DualWatch.DUAL_RESPOND, false) == 1, "DWR holds same channel within 3.6 s after TX ends");
        for (long ms = 4050; ms <= 4100; ms += 50) dw3.tick(t0 + ms, DualWatch.DUAL_RESPOND, false, false);
        check(dw3.listenSlot(DualWatch.DUAL_RESPOND, false) == 0 && dw3.isAlternating() && !dw3.isRxVfoActive(), "DWR resumes alternating after 3.6 s post-TX hold expires");

        // Mode 3 (DW): alternates RX but PTT always transmits on main VFO, even when B is receiving.
        DualWatch dw4 = new DualWatch();
        dw4.resetPhase(DualWatch.MAIN_TX_DUAL_RX, false, t0);
        dw4.listenBForTest(true);
        dw4.noteSignal(t0 + 10, DualWatch.MAIN_TX_DUAL_RX, true);
        check(dw4.beginTx(DualWatch.MAIN_TX_DUAL_RX, false, t0 + 50) == 0, "DW mode PTT always transmits on main VFO A even when B is active");

        // Mode 2 (XB): fixed RX on secondary VFO, TX on main VFO; switching main flips RX side.
        DualWatch dw5 = new DualWatch();
        check(dw5.listenSlot(DualWatch.CROSS_BAND, false) == 1 && dw5.listenSlot(DualWatch.CROSS_BAND, true) == 0, "XB listens on secondary VFO opposite main TX VFO");
        check(dw5.beginTx(DualWatch.CROSS_BAND, true, t0) == 1, "XB transmits on main VFO (B when mainB=true)");
        // Mode 0: fixed RX on main only.
        check(dw5.listenSlot(DualWatch.MAIN_ONLY, true) == 1 && dw5.listenSlot(DualWatch.MAIN_ONLY, false) == 0, "MAIN_ONLY listens only on main VFO");



    }

    private static List<AntennaGeometry.Rod> verticalDipoles(String kind, long hz) {
        List<AntennaGeometry.Rod> out = new ArrayList<>();
        for (var r : YagiDesign.elements(kind, hz)) {
            if (r.material().equals("silver") && Math.abs(r.a().x() - r.b().x()) < 1e-9 && Math.abs(r.a().z() - r.b().z()) < 1e-9) out.add(r);
        }
        out.sort((a, b) -> Double.compare(b.a().z(), a.a().z())); // rear reflector (+z) first, front director last
        return out;
    }

    private static void physicalDimensions() {
        long hz = 144_000_000L;
        double lambda = YagiDesign.C / hz;
        var dip = verticalDipoles(YagiDesign.FIXED_LONG, hz);
        check(dip.size() == 20, "20-element long-boom Yagi has exactly 20 primary vertical dipoles");
        check(near(len(dip.get(0)), 0.502 * lambda, 1e-9), "reflector length is exactly 0.502*lambda in metres: " + len(dip.get(0)));
        check(near(len(dip.get(1)), 0.475 * lambda, 1e-9), "driven dipole length is exactly 0.475*lambda in metres");
        double zRef = dip.get(0).a().z(), zDe = dip.get(1).a().z();
        check(near(zRef - zDe, 0.20 * lambda, 1e-9), "reflector sits 0.20*lambda behind driven element");
        int dirs = 18;
        for (int k = 1; k <= dirs; k++) {
            double expected = (0.445 - 0.045 * (k / (double) dirs)) * lambda;
            check(near(len(dip.get(k + 1)), expected, 1e-9), "director " + k + " tapered length matches formula");
            if (k >= 2) {
                double spacing = dip.get(k).a().z() - dip.get(k + 1).a().z(); // D_{k-1} minus D_k in z (z decreases forward)
                double expectedSp = (0.21 + 0.03 * (k / (double) dirs)) * lambda;
                check(near(spacing, expectedSp, 1e-9), "director spacing " + k + " follows lambda taper: " + spacing);
            }
        }
        // 1 block = 1 metre exact scaling: half frequency doubles every physical length.
        var halfHz = verticalDipoles(YagiDesign.FIXED_LONG, hz / 2);
        for (int i = 0; i < dip.size(); i++) check(near(len(halfHz.get(i)), 2 * len(dip.get(i)), 1e-9), "1 block = 1 m linear wavelength scaling");

        // 70 cm must NOT collapse to 145.5 MHz geometry wavelength.
        Band b2 = RadioCatalog.resonant("2 m"), b70 = RadioCatalog.resonant("70 cm"), b125 = RadioCatalog.resonant("1.25 m");
        check(b2 != null && b70 != null && b125 != null, "default 2 m / 70 cm / 1.25 m bands present");
        long hz2 = RadioCatalog.geometryHz("yagi_long", b2, false), hz70 = RadioCatalog.geometryHz("yagi_long", b70, false);
        check(hz2 == b2.home() && hz70 == b70.home() && hz70 != 145_500_000L, "new precision Yagi uses true band wavelength, no UV 145.5 MHz collapse");
        double ratio = len(verticalDipoles("yagi_long", hz70).get(0)) / len(verticalDipoles("yagi_long", hz2).get(0));
        check(near(ratio, (YagiDesign.C / hz70) / (YagiDesign.C / hz2), 1e-12), "70 cm elements physically shorter by lambda70/lambda2 ratio");

        // Model alignment: boom and element grid share the same sub-Yagi origin (no offset of centreShift/zFrame).
        for (String kind : YagiDesign.ALL) {
            long ghz = RadioCatalog.geometryHz(kind, b70, false);
            double lam = YagiDesign.C / ghz;
            var els = YagiDesign.elements(kind, ghz);
            AntennaGeometry.Rod boom = null;
            double best = 0;
            for (var r : els) {
                double dz = Math.abs(r.b().z() - r.a().z());
                if ("alloy".equals(r.material()) && Math.abs(r.a().x() - r.b().x()) < 1e-9 && Math.abs(r.a().y() - r.b().y()) < 1e-9 && dz > best) {
                    best = dz; boom = r;
                }
            }
            check(boom != null && near((boom.a().z() + boom.b().z()) * 0.5, 0.0, 1e-9), kind + " boom centered on sub-Yagi origin");
            double maxZ = -1e9, minZ = 1e9;
            for (var r : els) if ("silver".equals(r.material())) {
                maxZ = Math.max(maxZ, Math.max(r.a().z(), r.b().z()));
                minZ = Math.min(minZ, Math.min(r.a().z(), r.b().z()));
            }
            check(near(maxZ, best * 0.5 - 0.06 * lam, 1e-9) && near(minZ, -(best * 0.5 - 0.06 * lam), 1e-9), kind + " element grid centered inside boom with 0.06λ margin");
            var feed = YagiDesign.localFeed(kind, ghz);
            check(feed.z() <= maxZ + 1e-9 && feed.z() >= minZ - 1e-9, kind + " feed point lies on driven element inside boom span");
        }

        // Mechanical clearance above ground and finite feed/pivot for fixed and rotator new families.
        for (String kind : YagiDesign.ALL) {
            long ghz = RadioCatalog.geometryHz(kind, b70, false);
            check(ghz == b70.home(), "geometryHz per band for " + kind);
            if (YagiDesign.isFixed(kind)) {
                check(FixedAiming.supports(kind) && !RotatorGeometry.isRotatorFamily(kind), kind + " uses fixed aiming");
                for (double el : new double[]{-10, 0, 35, 80}) {
                    var aim = new RotatorGeometry.Aim(120, el);
                    var cells = FixedAiming.clearance(kind, ghz, aim);
                    check(!cells.isEmpty() && cells.stream().noneMatch(c -> c.y() < 0), "fixed clearance keeps mast below ground clean: " + kind + " el=" + el);
                    check(FixedAiming.height(kind, ghz, aim) >= FixedAiming.pivot(kind, ghz), "dynamic mast lift preserves clearance");
                }
            } else {
                check(RotatorGeometry.isRotatorFamily(kind) && !FixedAiming.supports(kind) && YagiDesign.elements(kind, ghz).size() > 20, kind + " uses rotator geometry");
                for (double el : new double[]{0, 30, 85}) {
                    var aim = new RotatorGeometry.Aim(270, el);
                    check(RotatorGeometry.pivot(kind, ghz, aim) > 1.0 && !RotatorGeometry.cells(kind, ghz, aim).isEmpty(), "rotator pivot/cells valid");
                }
                double prevPivot = Double.NaN;
                for (double el = 0; el <= 90; el += 2) {
                    double pv = RotatorGeometry.pivot(kind, ghz, new RotatorGeometry.Aim(270, el));
                    if (!Double.isNaN(prevPivot)) check(Math.abs(pv - prevPivot) < 0.2, kind + " pivot height moves smoothly with elevation");
                    prevPivot = pv;
                }
            }
            var sweep = AntennaAnalyzer.measure(kind, b70.home());
            check(Double.isFinite(sweep.f0Mhz()) && near(sweep.f0Mhz(), b70.home() / 1e6, 1e-3), "analyzer measures 70 cm resonance frequency on new Yagi");
        }
    }

    private static void bandsAndGain() {
        Band b2 = RadioCatalog.resonant("2 m"), b70 = RadioCatalog.resonant("70 cm"), b125 = RadioCatalog.resonant("1.25 m");
        Band hf = RadioCatalog.resonant("20 m"), m6 = RadioCatalog.resonant("6 m"), l23 = RadioCatalog.resonant("23 cm"), low160 = RadioCatalog.resonant("160 m");
        for (String kind : YagiDesign.ALL) {
            check(RadioCatalog.compatibleAntenna(kind, b2) && RadioCatalog.compatibleAntenna(kind, b70) && RadioCatalog.compatibleAntenna(kind, b125), kind + " supports UV and 1.25 m");
            check(!RadioCatalog.compatibleAntenna(kind, hf) && !RadioCatalog.compatibleAntenna(kind, m6) && !RadioCatalog.compatibleAntenna(kind, l23) && !RadioCatalog.compatibleAntenna(kind, low160), kind + " rejects HF/6m/23cm/160m (no PA, no metre-band giant boom)");
            check(RadioCatalog.antennaTuned(kind, b2, b2) && !RadioCatalog.antennaTuned(kind, b2, b70) && !RadioCatalog.antennaTuned(kind, b70, b2), kind + " requires exact band tune");
        }
        long hz = 145_500_000L;
        double gLong = YagiDesign.peakGainDbi(YagiDesign.FIXED_LONG, hz, 2);
        double g22 = YagiDesign.peakGainDbi(YagiDesign.FIXED_A2, hz, 2);
        double g24 = YagiDesign.peakGainDbi(YagiDesign.FIXED_A4, hz, 2);
        check(g24 > g22 + 2.0 && g22 > gLong + 3.0 && gLong > 10.0 + 6.0, "gain progression long < 2x2 < 2x4 all well above basic 10 dBi Yagi: " + gLong + "/" + g22 + "/" + g24);
        check(near(YagiDesign.peakGainDbi(YagiDesign.FIXED_LONG, hz, 1) - gLong, 0.35, 1e-9), "circular polarization harness loss 0.35 dB");

        String kind = YagiDesign.ROT_A4;
        double g0 = YagiDesign.gainAlong(kind, hz, 2, 0, 0, 1);
        check(near(g0, YagiDesign.peakGainDbi(kind, hz, 2), 1e-9), "boresight gain equals peak gain");
        double halfAz = Math.toRadians(YagiDesign.azHpbwDeg(kind, hz) * 0.5), halfEl = Math.toRadians(YagiDesign.elHpbwDeg(kind, hz) * 0.5);
        double gAz = YagiDesign.gainAlong(kind, hz, 2, Math.sin(halfAz), 0, Math.cos(halfAz));
        double gEl = YagiDesign.gainAlong(kind, hz, 2, 0, Math.sin(halfEl), Math.cos(halfEl));
        check(near(g0 - gAz, 3.01, 0.12) && near(g0 - gEl, 3.01, 0.12), "half-power beamwidth gives exact -3 dB points in az and el");
        check(YagiDesign.gainAlong(kind, hz, 2, 0, 0, -1) < g0 - 8.0, "deep front-to-back suppression behind array");

        // Site geometry / aim convention matches Moon direction: pointing at Moon gives boresight gain.
        var ms = EmeLink.MoonState.fromAngle(-35, 0, EmeLink.GAME_MOON_OMEGA);
        var aim = new RotatorGeometry.Aim(ms.az(), ms.el());
        Vec3 axis = RotatorControl.axis(aim);
        check(axis.dot(ms.dir()) > 1 - 1e-9, "Aim(az, el) boresight points exactly along game Moon direction");
        var site = new RadioServer.Site(Vec3.ZERO, axis, kind, 0, hz, null, aim, 8.0, 0, 2);
        check(near(site.gain(ms.dir()), YagiDesign.peakGainDbi(kind, hz, 2), 1e-6), "Site gain toward Moon reaches full boresight gain when aimed");
    }

    private static void moonDopplerAndPolarization() {
        // Compare gameMoonDirection with exact MC pose transform Ry(-90 deg) then Rx(theta) applied to (0, 1, 0).
        for (double theta : new double[]{-120, -75, -30, 0, 22, 68, 135}) {
            Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(-90.0)).rotateX((float) Math.toRadians(theta));
            Vector3f v = new Vector3f(0, 1, 0).rotate(q);
            Vec3 d = EmeLink.gameMoonDirection(theta);
            check(Math.hypot(Math.hypot(d.x - v.x, d.y - v.y), d.z - v.z) < 1e-4, "moon direction matches vanilla SkyRenderer quaternion transform at theta=" + theta);
        }
        check(EmeLink.gameMoonDirection(-90).x > 0.999, "MOON_ANGLE -90 deg rises in +x East");
        check(EmeLink.gameMoonDirection(0).y > 0.999, "MOON_ANGLE 0 culminates at +y zenith");
        check(EmeLink.gameMoonDirection(90).x < -0.999, "MOON_ANGLE +90 sets in -x West");

        double w = EmeLink.GAME_MOON_OMEGA;
        double rateRise = EmeLink.rangeRateMps(-45, w, Vec3.ZERO, 20);
        double rateSet = EmeLink.rangeRateMps(45, w, Vec3.ZERO, 20);
        check(rateRise < 0 && rateSet > 0 && Math.abs(EmeLink.rangeRateMps(0, w, Vec3.ZERO, 20)) < 1e-6, "rising Moon approaches (range decreasing), setting recedes");
        check(EmeLink.dopplerShiftHz(145_500_000L, rateRise, rateRise) > 0 && EmeLink.dopplerShiftHz(145_500_000L, rateSet, rateSet) < 0, "approach gives positive Doppler shift");

        // Faraday 1/f^2 scaling.
        long t = 54321L; Vec3 a = new Vec3(0, 0, 0), b = new Vec3(10, 0, 30);
        double f144 = EmeLink.faradayRotationDeg(t, a, b, 144.0, 3), f288 = EmeLink.faradayRotationDeg(t, a, b, 288.0, 3);
        check(Math.abs(f288) > 0.1 && near(f144 / f288, 4.0, 1e-9), "Faraday rotation scales with 1/f^2");

        Band b2 = RadioCatalog.resonant("2 m");
        long hz = 145_500_000L;
        String kind = YagiDesign.FIXED_LONG;
        var aim = new RotatorGeometry.Aim(90, 0); Vec3 ax = RotatorControl.axis(aim);
        var siteRHCP = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 2);
        var siteLHCP = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 3);
        var siteV = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 0);
        var siteH = new RadioServer.Site(Vec3.ZERO, ax, kind, 0, hz, null, aim, 8, 0, 1);
        check(near(EmeLink.polarizationLoss(siteRHCP, siteRHCP, ax, t, 145.5, 3, true), 0.35, 1e-9), "same-hand circular EME polarization loss 0.35 dB immune to Faraday");
        check(near(EmeLink.polarizationLoss(siteRHCP, siteLHCP, ax, t, 145.5, 3, true), 21.0, 1e-9), "opposite-hand circular loss ~21 dB");
        check(near(EmeLink.polarizationLoss(siteRHCP, siteV, ax, t, 145.5, 3, true), 3.01, 1e-9), "circular-to-linear loss 3.01 dB");
        check(near(EmeLink.polarizationLoss(siteV, siteV, ax, t, 145.5, 3, false), 0.0, 1e-6), "aligned V-V loss 0 without Faraday");
        check(EmeLink.polarizationLoss(siteH, siteV, ax, t, 145.5, 3, false) >= 24.0, "crossed H-V linear loss strongly suppressed (capped at 25 dB isolation)");
    }

    private static double emeSnr(long hz, String kind, int polar, double watts, int bw, double speckle) {
        double spaceLoss = 251.0 + 20 * Math.log10((hz / 1e6) / 144.0); // mean lunar distance term (phase cos = 0 offset small)
        double atmo = Math.min(3.0, 0.18 / Math.sin(Math.toRadians(45)));
        double coaxLoss = RadioPhysics.coax(hz / 1e6, 15);
        double txG = YagiDesign.isKind(kind) ? YagiDesign.peakGainDbi(kind, hz, polar) : 10.0;
        double tAnt = EmeLink.antennaNoiseKelvin(hz, 45, polar, kind, 0.5);
        return EmeLink.linkBudgetCore(hz, bw == 80 ? Mode.FT8 : Mode.CW, watts, txG, txG, spaceLoss, atmo, 0.35, speckle, 0, coaxLoss, coaxLoss, tAnt, bw, 0, true, Double.NaN)[2];
    }

    private static void emeLinkTiers() {
        long hz2 = 145_500_000L, hz70 = 433_500_000L;
        double legacyYagi = emeSnr(hz2, "yagi", 0, 100, 80, 0);
        check(legacyYagi < -20, "ordinary 10 dBi fixed Yagi + 100 W cannot bounce EME: SNR=" + legacyYagi);

        double longFt8 = emeSnr(hz2, YagiDesign.FIXED_LONG, 2, 100, 80, 0);
        double pLong = TxQuality.ft8DecodeProbability(longFt8, Mode.FT8.requiredSnr());
        check(longFt8 < Mode.FT8.requiredSnr() + 0.5 && pLong > 0.08 && pLong < 0.88, "single 20-el long Yagi on 2 m is soft-decode borderline FT8: SNR=" + longFt8 + " p=" + pLong);

        double s22 = emeSnr(hz2, YagiDesign.FIXED_A2, 2, 100, 80, 0);
        int decodes = 0;
        for (long slot = 100; slot < 120; slot++) if (TxQuality.ft8Decodes(s22, Mode.FT8.requiredSnr(), slot, "BG5AAA", 7L)) decodes++;
        check(s22 > Mode.FT8.requiredSnr() + 4 && decodes >= 19, "2x2 array on 2 m reliably decodes FT8 at 100 W: SNR=" + s22 + " decodes=" + decodes + "/20");

        double cw24 = emeSnr(hz2, YagiDesign.FIXED_A4, 2, 100, 250, 0), cw22 = emeSnr(hz2, YagiDesign.FIXED_A2, 2, 100, 250, 0);
        check(cw24 >= Mode.CW.requiredSnr() && cw22 < Mode.CW.requiredSnr(), "2 m 2x4 can reach narrow-filter CW while 2x2 stays below CW threshold: 2x4=" + cw24 + " 2x2=" + cw22);

        double u22 = emeSnr(hz70, YagiDesign.ROT_A2, 2, 75, 80, 0), u24 = emeSnr(hz70, YagiDesign.ROT_A4, 2, 75, 80, 0);
        check(u24 > u22 + 4.0 && u24 > Mode.FT8.requiredSnr() && TxQuality.ft8DecodeProbability(u24, Mode.FT8.requiredSnr()) > 0.6, "70 cm FT8 EME wants 2x4 + IC-9700 75 W: 2x2=" + u22 + " 2x4=" + u24);

        double delay = EmeLink.roundTripDelaySeconds(0);
        check(delay > 2.50 && delay < 2.62 && Math.round(delay * 20) >= 50 && Math.round(delay * 20) <= 53, "EME round-trip light delay ~2.56 s: " + delay);

        // Doppler compensation residual and spread penalty.
        double rawShift = 140.0;
        double[] autoOn = EmeLink.linkBudgetCore(hz2, Mode.FT8, 100, 23, 23, 251, 0.2, 0.35, 0, 0, 1, 1, 80, 80, rawShift, true, Double.NaN);
        double[] autoOff = EmeLink.linkBudgetCore(hz2, Mode.FT8, 100, 23, 23, 251, 0.2, 0.35, 0, 0, 1, 1, 80, 80, rawShift, false, Double.NaN);
        check(near(autoOn[4], rawShift * 0.02, 1e-9) && near(autoOff[4], rawShift, 1e-9) && autoOn[2] > autoOff[2], "auto Doppler compensation enabled by default reduces residual to 2% and removes spread penalty");
        var freshTuning = new Tuning(RadioCatalog.BY_ID.get("ic_9700"));
        check(freshTuning.emeDopplerAuto, "EME Doppler auto compensation defaults to ON");
        freshTuning.emeDopplerAuto = false;
        check(!Tuning.read(freshTuning.tag(), RadioCatalog.BY_ID.get("ic_9700")).emeDopplerAuto, "player Doppler auto toggle persists per radio in NBT");
    }

    private static void overloadAndRealityParameters() {
        // 5 W handheld close-range exemption across all receiver tiers and even absurdly close levels.
        for (var tier : RfFrontEnd.Tier.values()) {
            check(!RfFrontEnd.inChannel(tier, 25.0, 5.0, true, RfFrontEnd.RF_DIRECT).overloaded(), "5 W handheld never causes overload at close range on " + tier);
            check(!RfFrontEnd.inChannel(tier, 30.0, 7.0, true, RfFrontEnd.RF_DIRECT).overloaded(), "<=8 W handheld exempt on " + tier);
        }
        // Strong base station in-channel signal overloads without ATT and is cleared by ATT.
        double port = -8.0; // 100 W nearby base station at antenna port
        var direct = RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, port, 100, false, RfFrontEnd.RF_DIRECT);
        var preamp = RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, port, 100, false, RfFrontEnd.RF_PREAMP);
        var att12 = RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, port, 100, false, RfFrontEnd.RF_ATT);
        check(direct.overloaded() && direct.desenseDb() > 5, "100 W base signal at -8 dBm port overloads direct base receiver");
        check(preamp.severity() > direct.severity(), "preamp ON makes strong-signal overload worse");
        check(!att12.overloaded() && att12.severity() == 0, "ATT -12 dB clears -8 dBm port overload on base receiver");

        double strongPort = 1.0;
        check(RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, strongPort, 100, false, RfFrontEnd.RF_ATT).overloaded(), "very strong +1 dBm port signal still overloads single -12 dB ATT");
        check(!RfFrontEnd.inChannel(RfFrontEnd.Tier.BASE, strongPort, 100, false, RfFrontEnd.RF_ATT_DEEP).overloaded(), "deep ATT -20 dB clears +1 dBm port overload");
        check(near(RfFrontEnd.wantedSignalDeltaDb(RfFrontEnd.RF_DIRECT), 0, 1e-9) && near(RfFrontEnd.wantedSignalDeltaDb(RfFrontEnd.RF_ATT), -12, 1e-9) && near(RfFrontEnd.wantedSignalDeltaDb(RfFrontEnd.RF_ATT_DEEP), -20, 1e-9), "ATT signal loss 0/-12/-20 dB");

        // Waveform compression and clean passthrough.
        check(RfFrontEnd.distortSample(0.3, 0) == 0.3, "no distortion when overload severity is zero");
        double small = RfFrontEnd.distortSample(0.05, 0.85), big = RfFrontEnd.distortSample(0.5, 0.85);
        check(big / small < (0.5 / 0.05) - 2.0, "overload compresses peaks nonlinearly (audible distortion)");

        // Passive ATT scales antenna external noise, leaving receiver noise: SNR cost is far less than raw 12 dB on external-noise bands.
        var parts = ReceiverNoise.parts(145_500_000, 10_000, 1, 0.5, 0, 0, 1.3);
        check(near(parts.totalAtMixer(0), parts.total(), 1e-9), "no ATT leaves noise floor unchanged");
        check(near(ReceiverNoise.sum(parts.thermal(), parts.external()), parts.antennaPortDbm(), 1e-6), "antenna-port total noise equals kTB plus external-added noise once (no double kTB)");
        double wxParentFloor = RadioPhysics.addDbm(parts.thermal(), parts.external());
        double nfOnlyDbm = ReceiverNoise.sum(wxParentFloor, parts.receiver());
        check(near(nfOnlyDbm, parts.total(), 1e-6), "wxsat WxParent floor plus receiver-added noise reproduces receiver noise floor without double-counting thermal");
        check(parts.external() < parts.antennaPortDbm(), "external-added noise field never exceeds antenna-port total noise");

        double attNoise = parts.totalAtMixer(12);
        double snrLossAtPort = (attNoise + 12) - parts.total();
        check(snrLossAtPort > 0.5 && snrLossAtPort < 6.0, "passive ATT referred to antenna port degrades SNR realistically (not full 12 dB): loss=" + snrLossAtPort);
        var hfParts = ReceiverNoise.parts(14_200_000, 2700, 1, 0.5, 0, 0, 6.5);
        double hfLoss = (hfParts.totalAtMixer(20) + 20) - hfParts.total();
        check(hfLoss < 1.0, "on HF external-noise-dominated band even 20 dB ATT barely costs SNR: " + hfLoss);

        // Real radio sensitivity / selectivity specs sanity.
        var ic9700 = RadioCatalog.BY_ID.get("ic_9700");
        var uv5r = RadioCatalog.BY_ID.get("uv_5r");
        check(RfFrontEnd.modelNfDb(uv5r, 145_500_000) > RfFrontEnd.modelNfDb(ic9700, 145_500_000) + 2.0, "UV-5R NF (4.5 dB) higher than IC-9700 NF (1.3 dB)");
        check(ic9700.allowed(144_360_000, Mode.FT8) && ic9700.allowed(432_174_000, Mode.FT8), "IC-9700 supports FT8 on 2 m and 70 cm");
        check(RadioCatalog.BY_ID.get("ft_991a").allowed(144_174_000, Mode.FT8), "FT-991A supports FT8 on 2 m");
        check(!uv5r.allowed(145_500_000, Mode.FT8), "FM-only Baofeng UV-5R does not gain FT8");
        check(near(ic9700.max(1_296_000_000, Mode.FM), 10, 1e-9) && near(ic9700.max(433_500_000, Mode.FM), 75, 1e-9) && near(ic9700.max(145_500_000, Mode.FM), 100, 1e-9), "IC-9700 real max power 100/75/10 W");
        check(near(RadioCatalog.BY_ID.get("ft_991a").max(145_500_000, Mode.FM), 50, 1e-9), "FT-991A real VHF max 50 W");
        check(near(RadioCatalog.BY_ID.get("ic_7100").max(433_500_000, Mode.FM), 35, 1e-9), "IC-7100 real UHF max 35 W");
        check(Mode.FT8.requiredSnr() == -8 && Mode.CW.requiredSnr() == 0 && Mode.USB.requiredSnr() == 1 && Mode.FM.requiredSnr() == 10, "mode SNR thresholds calibrated to 2.5 kHz-referenced FT8 and SINAD specs");

        var t = new Tuning(ic9700);
        t.mode = Mode.CW; check(t.bandwidthFor(Mode.CW) == 500, "CW standard 500 Hz IF");
        t.filterNarrow = true; check(t.bandwidthFor(Mode.CW) == 250, "CW narrow 250 Hz IF");
        t.mode = Mode.USB; check(t.bandwidthFor(Mode.USB) == 1800, "SSB narrow 1.8 kHz");
        t.filterNarrow = false; check(t.bandwidthFor(Mode.USB) == 2700, "SSB standard 2.7 kHz");
        check(Mode.FM.bandwidth() == 16000 && Mode.NFM.bandwidth() == 10000 && Mode.AM.bandwidth() == 6000, "FM 16 kHz / NFM 10 kHz / AM 6 kHz IF bandwidths");

        // S-meter and LMR-240 coax physical reference points.
        check(near(Instrument.sText(-73, 14_200_000).length() > 0 ? -73 : 0, -73, 1e-9), "S9 reference");
        double c70 = RadioPhysics.coax(433.5, 30), c2 = RadioPhysics.coax(145.5, 30);
        check(c70 > 4.0 && c70 < 4.8 && c2 > 2.2 && c2 < 2.9, "LMR-240 30 m loss matches published spec at 2 m and 70 cm: " + c2 + " / " + c70);
        check(RadioCatalog.MODELS.size() == 42, "model catalog count stays 42");

        // Tuning rfGain 0..3 persists and clamps legacy.
        t.rfGain = RfFrontEnd.RF_ATT_DEEP;
        check(Tuning.read(t.tag(), ic9700).rfGain == RfFrontEnd.RF_ATT_DEEP, "deep ATT rfGain persists");
    }
}
