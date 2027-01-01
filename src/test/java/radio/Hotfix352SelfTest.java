package radio;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import java.lang.reflect.Proxy;
import java.util.*;

/** Offline regression checks for 3.5.2 fixes (no game server, no network sockets). */
final class Hotfix352SelfTest {
    private Hotfix352SelfTest() {}
    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError("3.5.2 hotfix: " + why); }

    static void run() throws Exception {
        switchTopology();
        qsoPagingAndCodec();
        retiredModesAndMigration();
        satelliteRestore();
        dualWatchGapsAndHold();
        pureBridgeAndWeather();
    }

    private static SwitchTopology.Node sw(String id, boolean on, int ch, SwitchTopology.Link... links) {
        return new SwitchTopology.Node(id, true, on, ch, List.of(links));
    }
    private static SwitchTopology.Node dev(String id, SwitchTopology.Link... links) {
        return new SwitchTopology.Node(id, false, true, 0, List.of(links));
    }
    private static SwitchTopology.Link lk(String peer, int localPort, long metres) {
        return new SwitchTopology.Link(peer, localPort, metres);
    }

    private static void switchTopology() {
        // Basic single switch A/B conduction and off-switch isolation.
        var base = new LinkedHashMap<String, SwitchTopology.Node>();
        base.put("r1", dev("r1", lk("sw1", 0, 5)));
        base.put("sw1", sw("sw1", true, 0, lk("r1", -1, 5), lk("a1", 0, 10), lk("a2", 1, 12)));
        base.put("a1", dev("a1", lk("sw1", 0, 10)));
        base.put("a2", dev("a2", lk("sw1", 1, 12)));
        var r = SwitchTopology.reachable(base, "r1");
        require(r.containsKey("a1") && !r.containsKey("a2"), "channel A reaches only antenna A");
        require(r.get("a1").metres() == 15 && r.get("a1").switches() == 1 && r.get("a1").firstPeer().equals("sw1"), "path cable metres and switch count exact");
        require(SwitchTopology.reachable(base, "a1").containsKey("r1") && !SwitchTopology.reachable(base, "a2").containsKey("r1"), "reverse RF path symmetric on selected OUT");
        base.put("sw1", sw("sw1", true, 1, lk("r1", -1, 5), lk("a1", 0, 10), lk("a2", 1, 12)));
        r = SwitchTopology.reachable(base, "r1");
        require(!r.containsKey("a1") && r.containsKey("a2") && r.get("a2").metres() == 17, "switching to B changes conducted RF target");
        require(SwitchTopology.controlReachable(base, "r1", 64).containsAll(List.of("a1", "a2")), "control plane reaches rotators on unselected OUT channels too");
        base.put("sw1", sw("sw1", false, 1, lk("r1", -1, 5), lk("a1", 0, 10), lk("a2", 1, 12)));
        require(SwitchTopology.reachable(base, "r1").isEmpty() && SwitchTopology.reachable(base, "a1").isEmpty(), "off/burnt switch isolates RF both ways");

        // Two-level cascade R -> S1(IN/OUT1) -> S2(IN/OUT2) -> antenna, plus unselected branches.
        var casc = new LinkedHashMap<String, SwitchTopology.Node>();
        casc.put("r", dev("r", lk("s1", 0, 4)));
        casc.put("s1", sw("s1", true, 1, lk("r", -1, 4), lk("s2", 1, 6), lk("side", 0, 7)));
        casc.put("s2", sw("s2", true, 2, lk("s1", -1, 6), lk("target", 2, 9), lk("other", 3, 8)));
        casc.put("side", dev("side", lk("s1", 0, 7)));
        casc.put("target", dev("target", lk("s2", 2, 9)));
        casc.put("other", dev("other", lk("s2", 3, 8)));
        var cr = SwitchTopology.reachable(casc, "r");
        require(cr.containsKey("target") && !cr.containsKey("side") && !cr.containsKey("other"), "cascade respects both switches' selected OUT channels");
        require(cr.get("target").metres() == 4 + 6 + 9 && cr.get("target").switches() == 2 && cr.get("target").firstPeer().equals("s1"), "cascade cable metres counted once per cable and 2 switch hops");
        require(SwitchTopology.reachable(casc, "target").get("r").metres() == 19, "cascade reverse metres identical");

        // Parallel physical cables between the same pair of serials (distinct local ports) must not collapse.
        var par = new LinkedHashMap<String, SwitchTopology.Node>();
        par.put("r", dev("r", lk("s", 0, 100), lk("s", 1, 10)));
        par.put("s", sw("s", true, 0, lk("r", -1, 100), lk("r", -2, 10), lk("a", 0, 5)));
        par.put("a", dev("a", lk("s", 0, 5)));
        require(SwitchTopology.reachable(par, "r").get("a").metres() == 15, "parallel cables preserved and shortest physical path chosen");
        // Cycle graph must terminate and not loop forever.
        var cyc = new LinkedHashMap<String, SwitchTopology.Node>();
        cyc.put("r", dev("r", lk("s1", 0, 5), lk("s3", 1, 5), lk("loopAnt", 2, 3)));
        cyc.put("s1", sw("s1", true, 0, lk("r", -1, 5), lk("s2", 0, 5)));
        cyc.put("s2", sw("s2", true, 0, lk("s1", -1, 5), lk("s3", 0, 5)));
        cyc.put("s3", sw("s3", true, 0, lk("s2", -1, 5), lk("r", 0, 5)));
        cyc.put("loopAnt", dev("loopAnt", lk("r", 2, 3)));
        var cr2 = SwitchTopology.reachable(cyc, "r");
        require(cr2.containsKey("loopAnt") && cr2.size() < 20, "cyclic coax wiring terminates cleanly");
    }

    private static void qsoPagingAndCodec() throws Exception {
        var book = new QsoLog.Book();
        long base = 1_700_000_000_000L;
        for (int i = 0; i < 1500; i++) {
            QsoLog.add(book, new QsoLog.Entry(base + i * 1000L, "CALL" + i, "peer-" + i, 145_000_000L + i * 100_000L, "FT8", "-12", "电离层天波", 123.4, "CQ CALL BA3MCP JO31 73", -95));
        }
        require(book.entries.size() == 1500 && QsoLog.MAX_ENTRIES >= 5000, "logbook capacity raised and entries retained");
        require(QsoLog.pageCount(1500, 25) == 60 && QsoLog.clampPage(999, 1500, 25) == 59, "page count and page clamp");
        var p0 = QsoLog.page(book, 0, 25);
        var p59 = QsoLog.page(book, 59, 25);
        require(p0.size() == 25 && p59.size() == 25 && p0.get(0).utcMs > p0.get(24).utcMs, "newest-first slices");
        var nonDiv = new QsoLog.Book();
        for (int i = 0; i < 57; i++) nonDiv.entries.add(new QsoLog.Entry(base + i * 900_000L, "C" + i, "", 145_000_000L, "FM", "59", "直达", 1, "", -100));
        require(QsoLog.page(nonDiv, 99, 10).size() == 7 && QsoLog.pageCount(57, 10) == 6, "last partial page size");

        String json = QsoLog.pageJson(book, 0, 50, "");
        require(json.length() <= Packets.STATE_JSON_MAX && json.length() > 5000, "50-entry page comfortably fits State codec cap, len=" + json.length());
        String p1Json = QsoLog.pageJson(book, 1, 50, "");
        var parsed0 = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
        var parsed1 = com.google.gson.JsonParser.parseString(p1Json).getAsJsonObject();
        require(parsed0.get("page").getAsInt() == 0 && parsed1.get("page").getAsInt() == 1 && !parsed0.getAsJsonArray("entries").get(0).equals(parsed1.getAsJsonArray("entries").get(0)), "server page parameter selects distinct slices");

        var crazy = new QsoLog.Book();
        for (int i = 0; i < 60; i++) crazy.entries.add(new QsoLog.Entry(base + i, "=HYPERLINK(\"http://evil\")" + "x".repeat(300), "", 145_000_000L, "USB", "59", "直达", 10, "+SUM(1)".repeat(50), -80));
        String bounded = QsoLog.pageJson(crazy, 0, 50, "notice-测试");
        require(bounded.length() < Packets.STATE_JSON_MAX, "hostile oversized fields cannot overflow packet cap");

        // Corrupted rows/players must not discard healthy subsequent players' logs.
        UUID u1 = UUID.randomUUID(), u2 = UUID.randomUUID();
        String raw = "{\"" + u1 + "\":[123,null,{\"t\":1700000000000,\"pc\":\"OK1\",\"hz\":145500000},null],\"not-a-uuid\":[],\"" + u2 + "\":[{\"t\":1700000001000,\"pc\":\"OK2\",\"hz\":438500000}]}";
        var loaded = QsoLog.fromJson(raw);
        require(loaded.containsKey(u1) && loaded.containsKey(u2) && loaded.get(u2).entries.size() == 1 && loaded.get(u2).entries.get(0).peerCall.equals("OK2"), "per-entry fault isolation preserves subsequent players");
        String csv = QsoLog.toCsv(crazy);
        require(csv.contains("'=HYPERLINK") && csv.contains("'+SUM") && !csv.contains("'-12"), "CSV formula injection neutralized without breaking negative numeric reports");

        // Real Minecraft wire codec round-trip and cap enforcement.
        var regAccess = (RegistryAccess) Proxy.newProxyInstance(Hotfix352SelfTest.class.getClassLoader(), new Class<?>[]{RegistryAccess.class}, (p, m, args) -> Optional.empty());
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), regAccess);
        try {
            var payload = new Packets.State("qso", bounded);
            Packets.State.CODEC.encode(buf, payload);
            var decoded = Packets.State.CODEC.decode(buf);
            require(decoded.op().equals("qso") && decoded.json().equals(bounded), "Packets.State codec round-trips paged QSO JSON");
            boolean threw = false;
            try { Packets.State.CODEC.encode(buf, new Packets.State("qso", "a".repeat(Packets.STATE_JSON_MAX + 1))); }
            catch (Exception expected) { threw = true; }
            require(threw, "wire codec still rejects strings above 16,384 chars");
        } finally { buf.release(); }
    }

    private static void retiredModesAndMigration() {
        for (var m : RadioCatalog.MODELS) {
            require(!m.allowed(m.home(), RadioCatalog.Mode.DSTAR) && !m.allowed(m.home(), RadioCatalog.Mode.C4FM), "carrier-only stubs unselectable on " + m.id());
            require(m.initial() != RadioCatalog.Mode.DSTAR && m.initial() != RadioCatalog.Mode.C4FM, "initial mode never carrier stub");
        }
        var tag = new CompoundTag();
        tag.putLong("frequency", 145_850_000L); tag.putString("mode", "DSTAR");
        tag.putLong("frequency_b", 438_500_000L); tag.putString("mode_b", "C4FM");
        tag.putLong("mem0", 433_500_000L); tag.putString("mod0", "DSTAR");
        var m = RadioCatalog.BY_ID.get("ic_9700");
        var t = Tuning.read(tag, m);
        require(t.mode == RadioCatalog.Mode.FM && t.hz == 145_850_000L, "DSTAR NBT migrates to FM while keeping frequency");
        require(t.modeB() == RadioCatalog.Mode.FM && t.second == 438_500_000L, "VFO B C4FM NBT migrates to FM");
        require(t.memoryModes[0] == RadioCatalog.Mode.FM && t.memoryModes[0].ordinal() != RadioCatalog.Mode.APRS.ordinal(), "memory mode migrated");
        require(t.tag().getStringOr("mode", "").equals("FM"), "resaved NBT has no retired mode string");
        require(Tuning.parse("DSTAR", RadioCatalog.Mode.FM) == RadioCatalog.Mode.DSTAR && !m.allowed(t.hz, Tuning.parse("DSTAR", RadioCatalog.Mode.FM)), "explicit client mode=DSTAR command rejected by allowed()");
    }

    private static void satelliteRestore() {
        var sat = SatelliteService.byId(27607); // SO-50 up 145.85 MHz / down 436.795 MHz FM
        require(sat != null, "SO-50 in catalog");
        double rate = -2800.0;
        var m = RadioCatalog.BY_ID.get("ic_9700");

        // Single-VFO plan (explicit dualCapable=false overload).
        var t = new Tuning(m); t.satDopplerAuto = true;
        SatelliteService.applySatellitePlan(t, m, sat, rate, false, true, false);
        long baseRx = t.satBaseRx;
        SatelliteService.applySatellitePlan(t, m, sat, rate, true, false, false);
        require(Math.abs(t.hz - sat.up()) < 20_000, "single-VFO TX switches to uplink");
        boolean changed = SatelliteService.restoreDownlink(t, m, sat, rate, true);
        long wantRx = Math.round(baseRx + SatelliteService.downlinkShiftHz(rate, sat.down()));
        require(changed && t.bSelected == false && Math.abs(t.hz - wantRx) <= 1 && t.satLastA == t.hz, "TX end restores compensated downlink and syncs satLastA");
        long baseBefore = t.satBaseRx;
        SatelliteService.applySatellitePlan(t, m, sat, rate, false, false, false);
        require(t.satBaseRx == baseBefore, "restored downlink is not mis-absorbed as a manual trim");

        // Interrupted TX below horizon / rate unknown restores base downlink cleanly.
        t.hz = t.satBaseTx > 0 ? t.satBaseTx : sat.up();
        SatelliteService.restoreDownlink(t, m, sat, 0, false);
        require(Math.abs(t.hz - baseRx) <= 1, "rate-unavailable fallback restores nominal base downlink");
        t.bSelected = true;
        SatelliteService.clearAutoFollow(t, m, sat);
        require(t.satBaseRx == 0 && t.bSelected == false && Math.abs(t.hz - baseRx) <= 1, "clearAutoFollow restores RX and clears satellite base tags");

        // Dual-VFO split TX -> RX restore.
        var d = new Tuning(m); d.satDopplerAuto = true;
        SatelliteService.applySatellitePlan(d, m, sat, rate, false, true, true);
        SatelliteService.applySatellitePlan(d, m, sat, rate, true, false, true);
        require(d.bSelected && Math.abs(d.txHz() - sat.up()) < 25_000, "dual split selects B uplink on TX");
        SatelliteService.restoreDownlink(d, m, sat, rate, true);
        require(!d.bSelected && Math.abs(d.currentHz() - wantRx) <= 2, "dual split restores A compensated downlink after TX");
        // Switching tracked satellite directly (without cancel first) must rebind base RX/TX to the new satellite.
        var iss = SatelliteService.byId(25544);
        require(iss != null && iss.down() != sat.down(), "second satellite has distinct downlink");
        d.bSelected = true;
        SatelliteService.applySatellitePlan(d, m, iss, -1200.0, false, false, true);
        require(d.satBaseRx == iss.down() && d.satBaseTx == iss.up() && d.satFollowId == iss.id() && !d.bSelected, "switching satellite rebinds base RX/TX instead of reusing old satellite base");
        require(d.hz > 437_000_000L && d.hz < 439_000_000L, "VFO A moved to ISS 437.8 MHz downlink band, not old SO-50 436.795 MHz band");
        var rt = Tuning.read(d.tag(), m);
        require(rt.satFollowId == iss.id(), "satFollowId persists across NBT save/load");
    }

    private static void dualWatchGapsAndHold() {
        var dw = new DualWatch();
        dw.resetPhase(DualWatch.DUAL_RESPOND, false, 0);
        dw.noteSignal(0, DualWatch.DUAL_RESPOND, true, 900);
        dw.tick(500, DualWatch.DUAL_RESPOND, false, false);
        require(dw.inFormalRx(), "CW gap 500ms still bridged inside 900ms window");
        dw.tick(1100, DualWatch.DUAL_RESPOND, false, false);
        require(!dw.inFormalRx(), "CW formal RX ends after 900ms silence");
        dw.noteSignal(1200, DualWatch.DUAL_RESPOND, true, 120);
        dw.tick(1350, DualWatch.DUAL_RESPOND, false, false);
        require(!dw.inFormalRx(), "voice 120ms gap tolerance not polluted by prior CW 900ms");

        var dw2 = new DualWatch();
        dw2.resetPhase(DualWatch.DUAL_RESPOND, false, 0);
        dw2.tick(110, DualWatch.DUAL_RESPOND, false, false); // idle 100 ms alternation hops listen slot to B
        dw2.noteSignal(120, DualWatch.DUAL_RESPOND, true, 120);
        int txSlot = dw2.beginTx(DualWatch.DUAL_RESPOND, false, 130);
        require(txSlot == 1, "DWR beginTx picks active RX VFO B");
        boolean bSelectedDuringTx = txSlot == 1;
        for (long t = 50; t <= 6000; t += 50) dw2.tick(t, DualWatch.DUAL_RESPOND, bSelectedDuringTx, true);
        require(dw2.remainMs() == DualWatch.AFTER_TX_MS, "transmitting hold refresh keeps hold timer pinned");
        dw2.endTx(DualWatch.DUAL_RESPOND, 6050);
        dw2.tick(6100, DualWatch.DUAL_RESPOND, false, false); // caller restored bSelected to original main A
        require(!dw2.isAlternating() && dw2.remainMs() > 0 && dw2.remainMs() < DualWatch.AFTER_TX_MS, "post-TX 3.6s hold runs once transmission stops");
    }

    private static void pureBridgeAndWeather() {
        require(BridgeRules.isLoopbackEndpoint("http://127.0.0.1:25572"), "127.0.0.1 loopback");
        require(BridgeRules.isLoopbackEndpoint("http://localhost:25572/") && BridgeRules.isLoopbackEndpoint("http://[::1]:1"), "localhost and ::1 loopback");
        require(!BridgeRules.isLoopbackEndpoint("http://192.168.1.20:25572") && !BridgeRules.isLoopbackEndpoint("http://example.com:25572"), "LAN/public hosts are not loopback");
        require(!BridgeRules.isLoopbackEndpoint("not a uri"), "garbage URI safely non-loopback");
        require(radio.propagation.LiveSpaceWeather.ensure() != null, "ensure() side-effect-free accessor non-null");
        require(Thread.getAllStackTraces().keySet().stream().noneMatch(t -> t.getName().equals("hamradio-live-weather")), "client/init ensure() must not start live-weather network thread");
    }
}
