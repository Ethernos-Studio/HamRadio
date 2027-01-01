package radio;

public final class RadioSelfTest {
    private static void require(boolean value,String tag){if(!value)throw new AssertionError(tag);}
    public static void main(String[] args) throws Exception {
        short[] tone=new short[800];for(int i=0;i<tone.length;i++)tone[i]=(short)Math.round(12000*Math.sin(2*Math.PI*300*i/8000.0));
        short[] cvsdback=radio.audio.Cvsd.decode(radio.audio.Cvsd.encode(tone));
        double err=0,sig=0;for(int i=200;i<tone.length;i++){err+=Math.pow(cvsdback[i]-tone[i],2);sig+=Math.pow(tone[i],2);}
        require(Math.sqrt(err/sig)<0.3,"CVSD round trip keeps the waveform, got "+Math.sqrt(err/sig));
        require(radio.audio.Cvsd.bitrate()==8000,"CVSD runs at 8 kbit/s one bit per sample");
        var g3=new radio.aprs.Ax25.Frame(new radio.aprs.Ax25.Address("APRS",0,false),new radio.aprs.Ax25.Address("BA3MCP",9,false),java.util.List.of(new radio.aprs.Ax25.Address("WIDE1",1,false)),"9600 G3RUH".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        var g3back=radio.aprs.G3ruh.loopback(g3,20,7);
        require(g3back!=null&&g3back.source().toString().equals("BA3MCP-9"),"G3RUH 9600 recovers the source call");
        require(java.util.Arrays.equals(g3back.info(),g3.info()),"G3RUH 9600 payload intact");
        require(g3back.path().get(0).call().equals("WIDE1")&&!g3back.path().get(0).flag(),"digipeater path untouched before relay");
        require(radio.aprs.G3ruh.loopback(g3,-8,7)==null,"G3RUH discards garbage below the FCS threshold");
        var scr=new boolean[]{true,false,true,true,false,false,true,false,true,true,true,false,false,true,false,true,true};
        require(java.util.Arrays.equals(radio.aprs.G3ruh.descramble(radio.aprs.G3ruh.scramble(scr)),scr),"x^17+x^12+1 self-synchronising scrambler inverts");

        require(RadioPhysics.wireMeters(3,4,0)==5,"exact distance");
        require(RadioPhysics.wireMeters(5,1,0)==6,"ceil height");
        require(RadioPhysics.wireMeters(0,0,700)==700,"long wire");
        require(RadioPhysics.micInRange(100)&&!RadioPhysics.micInRange(100.01),"10m mic");
        require(RadioPhysics.daylight(11999)&&!RadioPhysics.daylight(12000)&&RadioPhysics.daylight(24000),"solar cycle");
        require(RadioPhysics.charge(990,100,5,1000)==10,"capacity");
        require(RadioPhysics.charge(0,100,400,1000)<RadioPhysics.charge(0,100,10,1000),"power wire loss");
        require(RadioPhysics.draw(5,10)>=5,"no power creation");
        require(Math.abs(RadioPhysics.freeSpace(145,1000)-RadioPhysics.freeSpace(145,100)-20)<1e-9,"P.525 scaling");
        require(Math.abs(RadioPhysics.coax(145,100)-2*RadioPhysics.coax(145,50))<1e-9,"coax length");
        require(RadioPhysics.coax(440,100)>RadioPhysics.coax(145,100),"coax frequency");
        require(RadioPhysics.dipole(0)>RadioPhysics.dipole(1)+10,"dipole axis");
        require(RadioPhysics.yagi(1,true)>RadioPhysics.yagi(0,true)+10,"portable beam");
        require(Math.abs(RadioPhysics.yagi(1,false)-10)<1e-6,"fixed Yagi keeps the calibrated 10 dBi boresight");
        require(RadioPhysics.yagiFrontToBack(false)>8&&RadioPhysics.yagiFrontToBack(true)>5,"Yagi front-to-back from the array");
        require(RadioPhysics.yagi(1,false)>RadioPhysics.yagi(.5,false)+3,"off-boresight rolloff");
        require(Math.abs(AntennaAnalyzer.swr(12,14.2,14.2)-1)<1e-9,"VSWR unity at resonance");
        require(AntennaAnalyzer.swr(12,14.2,14.2*1.03)>2,"3% off resonance is worse than 2:1");
        var sweep=AntennaAnalyzer.measure("yagi",14_200_000);
        require(sweep.bestSwr()<=1.01&&sweep.points().size()==81&&sweep.f0Mhz()>14&&sweep.f0Mhz()<15,"sweep covers the band and finds resonance");
        require(sweep.frontToBack()>8,"analyzer reports front-to-back");
        var cond=new SpaceWeather.Conditions(1,312_000,6.5,4,0,"平静");
        var forecast=radio.propagation.HfForecast.of(cond,RadioCatalog.bands,System.currentTimeMillis()/1000);
        require(forecast.muf()>3&&forecast.muf()<40&&forecast.luf()<forecast.muf(),"MUF/LUF stay physical");
        var live=radio.propagation.LiveSpaceWeather.parse("Solar flux 111 and estimated planetary A-index 20.\nThe estimated planetary K-index at 1200 UTC on 31 December was 3.67.",1_000L);
        require(live!=null&&live.sfi()==111&&live.aIndex()==20&&Math.abs(live.kp()-3.67)<1e-9,"NOAA wwv bulletin parses");
        require(radio.propagation.LiveSpaceWeather.parse("no indices here",1L)==null,"unparsable bulletin is rejected");
        require(radio.propagation.LiveSpaceWeather.parseIntervalSeconds("abc")==3600&&radio.propagation.LiveSpaceWeather.parseIntervalSeconds("10")==60&&radio.propagation.LiveSpaceWeather.parseIntervalSeconds("1800")==1800,"live weather interval parsing is fault-tolerant");
        require(!live.live(0)&&live.live(1000),"live feed rejects system clock rollback");
        require(forecast.bands().size()==RadioCatalog.bands.size()&&forecast.bands().stream().anyMatch(b->b.state().equals("稳定")),"forecast covers every band");
        require(RadioPhysics.skywave(14,1_000_000,true)<RadioPhysics.skywave(145,1_000_000,true),"HF skywave");
        require(RadioCatalog.MODELS.size()==42&&RadioCatalog.BY_ID.size()==42,"model IDs");
        for(var m:RadioCatalog.MODELS)require(m.allowed(m.home(),m.initial()),"valid preset "+m.id());
        var k5=RadioCatalog.BY_ID.get("uv_k5");require(k5.max(145500000,RadioCatalog.Mode.FM)==5&&!k5.allowed(145500000,RadioCatalog.Mode.AM),"K5 stock");
        require(Packets.decode(Packets.encode(0))==0&&Packets.decode(Packets.encode(-10000))<-9000,"audio conversion");
        require(Math.abs(AntennaGeometry.halfWave(1_800_000)-79.1118986)<.00001,"160 m physical scale");
        require(AntennaGeometry.HEIGHT==3,"mast height");
        var yagi=AntennaGeometry.elements("yagi",14_200_000);
        require(yagi.size()==4&&yagi.stream().allMatch(r->r.a().y()==3&&r.b().y()==3),"horizontal HF three-element Yagi plus boom");
        require(yagi.get(1).b().x()>yagi.get(2).b().x()&&yagi.get(2).b().x()>yagi.get(3).b().x(),"reflector, driven, director lengths");
        require(AntennaGeometry.height("inverted_v",1_800_000)>3&&AntennaGeometry.footprint("inverted_v",1_800_000,0).stream().noneMatch(c->c.y()<0),"inverted V extends mast to preserve clearance");
        var longDipole=AntennaPlacement.footprint("horizontal_dipole",net.minecraft.core.Direction.NORTH,RadioCatalog.resonant("20 m"),true);
        var shortDipole=AntennaGeometry.footprint("horizontal_dipole",54_000_000,0);
        require(longDipole.size()>shortDipole.size()&&longDipole.containsAll(shortDipole),"largest footprint encloses aligned shorter elements");
        var obstruction=new AntennaGeometry.Cell(19,3,0);var world=new java.util.HashSet<>(java.util.Set.of(obstruction));
        require(AntennaGeometry.blocked(longDipole,world::contains).equals(obstruction),"occupied: blocked without touching the world");
        world.clear();require(AntennaGeometry.blocked(longDipole,world::contains)==null,"resume after clearance");
        var vhf=RadioCatalog.resonant("2 m");var uhf=RadioCatalog.resonant("70 cm");var hf=RadioCatalog.resonant("20 m");var low=RadioCatalog.resonant("160 m");
        for(String ant:java.util.List.of("yagi","gp","uv_antenna")){
            require(RadioCatalog.antennaTuned(ant,vhf,uhf)&&RadioCatalog.antennaTuned(ant,uhf,vhf)&&!RadioCatalog.antennaTuned(ant,vhf,hf),"U/V forms one group "+ant);
            require(AntennaPlacement.footprint(ant,net.minecraft.core.Direction.NORTH,vhf,false).equals(AntennaPlacement.footprint(ant,net.minecraft.core.Direction.NORTH,uhf,false)),"U/V clearance fixed "+ant);
        }
        require(!RadioCatalog.sameDeployment("gp",RadioCatalog.resonant("23 cm"),vhf)&&!RadioCatalog.sameDeployment("gp",RadioCatalog.resonant("6 m"),hf),"independent single-band configurations");
        for(String ant:AntennaGeometry.TYPES)require(RadioCatalog.compatibleAntenna(ant,low)==ant.equals("inverted_v_160"),"160 m exclusive: "+ant);
        var inv=AntennaGeometry.elements("inverted_v_160",low.home());var r=inv.get(1);var apex=inv.get(0).a();
        require(Math.abs(Math.hypot(r.b().x()-apex.x(),r.b().y()-apex.y())-AntennaGeometry.quarterWave(low.home()))<1e-9,"correct slanted wire length");
        require(WireRoute.metres(3,0,4)==5&&WireRoute.metres(1,1,1)==2&&WireRoute.metres(-12,15,16)==25,"three-dimensional straight distance");
        require(RadioPorts.free("repeater",java.util.List.of(vhf,uhf),java.util.Set.of(),0)==0,"auto repeater TX first");
        require(RadioPorts.free("repeater",java.util.List.of(vhf,uhf),java.util.Set.of(0),1)==1&&!RadioPorts.accepts("repeater",1,uhf,true),"RX-only port unchanged");
        require(RadioPorts.free("repeater",java.util.List.of(vhf),java.util.Set.of(0,1),2)==-1,"no additional sockets");
        var old=new net.minecraft.nbt.CompoundTag();old.putInt("frequency",14200000);old.putInt("mem2",14100000);old.putString("mod2","USB");old.putString("call","K9ABC");old.putString("mode","USB");
        var batteryTag=old.copy();batteryTag.putLong("energy",10);batteryTag.putLong("capacity",1000);
        var afterOne=batteryTag.copy();afterOne.putLong("energy",9);
        var afterWear=afterOne.copy();afterWear.putLong("energy",0);afterWear.putLong("capacity",760);
        require(GearItems.batteryFieldsOnly(batteryTag,afterOne)&&GearItems.batteryFieldsOnly(afterOne,afterWear),"only energy or capacity change permits suppressing animation");
        afterWear.putString("antenna","portable_yagi");
        require(!GearItems.batteryFieldsOnly(afterOne,afterWear)&&!GearItems.batteryFieldsOnly(afterOne,afterOne),"retain attachment changes and only suppress actual energy change");
        var legacy=Tuning.read(old,RadioCatalog.BY_ID.get("ic_7300"));require(legacy.hz==14200000&&legacy.memories[2]==14100000&&legacy.call.equals("K9ABC")&&legacy.tag().getIntOr("frequency",0)==14200000,"old tagged frequency and memories remain intact");
        var rf=new Device.Link(new net.minecraft.core.BlockPos(55,75,2),"91cf8db0-9b0d-4c95-a488-5dad1712e6b1",27);
        var wire=new Device.Link(new net.minecraft.core.BlockPos(46,75,2),"b99e4a19-dd56-45ec-9c3f-93b7d48e9b5f",16);
        var ops=net.minecraft.nbt.NbtOps.INSTANCE;
        var legacyState=net.minecraft.nbt.TagParser.parseCompoundFully("{id:\"hamradio:device\",serial:\"870e3252-555e-499d-a275-78561fc2c9fa\",owner:\"555e5374-084d-4b24-a340-6f7e8a578615\",energy:1999L,shared:0b,enabled:1b,band:\"20 m\",docked:{id:\"hamradio:uv_k5\",count:1}}");
        legacyState.put("rf",Device.Link.CODEC.encodeStart(ops,rf).getOrThrow());
        legacyState.put("power",Device.Link.CODEC.listOf().encodeStart(ops,java.util.List.of(wire)).getOrThrow());legacyState.put("tuning",old);
        var noRegistry=net.minecraft.core.HolderLookup.Provider.create(java.util.stream.Stream.empty());
        var data=net.minecraft.world.level.storage.TagValueInput.create(net.minecraft.util.ProblemReporter.DISCARDING,noRegistry,legacyState);
        require(data.read("rf",Device.Link.CODEC).orElseThrow().equals(rf)&&data.listOrEmpty("power",Device.Link.CODEC).iterator().next().equals(wire),"legacy RF and power link codec with identity and cost");
        require(data.getLongOr("energy",0)==1999&&!data.getBooleanOr("shared",true)&&data.childOrEmpty("docked").getStringOr("id","").equals("hamradio:uv_k5"),"legacy storage/access and dock tag layout");
        var ic=RadioCatalog.BY_ID.get("ic_905");long mhz17=1763500000L;var b17=RadioCatalog.band(mhz17);
        require(ic.allowed(mhz17,RadioCatalog.Mode.FM)&&RadioCatalog.compatibleAntenna("microwave_dish",b17)&&!RadioCatalog.compatibleAntenna("gp",b17),"17cm radio and dish only");
        double aligned=RadioPhysics.wattsDbm(2)+2*RadioPhysics.dishGain(1)-RadioPhysics.freeSpace(mhz17/1e6,500)-2*RadioPhysics.coax(mhz17/1e6,15);
        require(aligned> -100 && RadioPhysics.dishGain(1)>RadioPhysics.dishGain(-1)+50,"17 cm aligned powered dishes have link margin");
        require(RadioPhysics.radioPathReady(true,true,"microwave_dish",b17,b17.name())&&!RadioPhysics.radioPathReady(true,true,"",b17,b17.name())&&!RadioPhysics.radioPathReady(true,true,"gp",b17,b17.name())&&!RadioPhysics.radioPathReady(false,true,"microwave_dish",b17,b17.name()),"17 cm rejects powered ordinary antennas, missing dishes and unpowered ends");
        require(!RadioCatalog.compatibleAntenna("microwave_dish",RadioCatalog.band(1296000000))&&RadioCatalog.compatibleAntenna("gp",RadioCatalog.band(1296000000)),"23cm old antenna behavior");
        var modern=new Tuning(ic);require(modern.freq(ic,10368100000L)&&Tuning.read(modern.tag(),ic).hz==10368100000L,"3cm long frequency round trip");
        require(TunerMatch.matched(14200000,14200000,TunerMatch.swr("horizontal_dipole",14200000,14200000)),"HF tuner resonant");
        require(!TunerMatch.matched(14300000,14200000,1.4)&&TunerMatch.swr("yagi",14300000,7100000)>5,"HF re-tune and range limit");
        var floor=-127;require(Math.abs(Spectrum.bin(14200000,floor,java.util.List.of())-floor)<1e-8,"no false peaks on empty band");
        var usb=java.util.List.of(new Spectrum.Signal(14200000,RadioCatalog.Mode.USB,2700,-78));
        require(Spectrum.bin(14201300,floor,usb)>Spectrum.bin(14198700,floor,usb)+20,"USB offset shape");
        var ext=new radio.api.ModelExtension.Spec(net.minecraft.resources.Identifier.parse("demo:sample"),"Test","Sample",false,java.util.List.of(5.0,10.0),java.util.Set.of(RadioCatalog.Mode.FM),java.util.Set.of("70 cm"));
        RadioCatalog.registerExtension(ext,"demo");require(RadioCatalog.BY_ID.get("demo:sample").allowed(433500000,RadioCatalog.Mode.FM),"extension isolated namespace");
        try{RadioCatalog.registerExtension(ext,"demo");throw new AssertionError("duplicate accepted");}catch(IllegalArgumentException expected){}
        require(Math.abs(WeatherPhysics.dust(7)-.5)<1e-10&&Math.abs(WeatherPhysics.dust(14)-.2)<1e-10,"nonlinear solar losses");
        for(int i=0;i<2000;i++)require(Math.abs(WeatherPhysics.fluctuation(20L*i,32))<=7,"generation bound");
        require(WeatherPhysics.burns(.499,false)&&!WeatherPhysics.burns(.5,false)&&WeatherPhysics.burns(.019,true)&&!WeatherPhysics.burns(.02,true)&&WeatherPhysics.cascades(.299)&&!WeatherPhysics.cascades(.3),"lightning probabilities");
        require(WeatherPhysics.protects(0,5,0)&&WeatherPhysics.protects(0,2,0)&&!WeatherPhysics.protects(0,5.01,0)&&!WeatherPhysics.protects(0,1.99,0),"lightning geometry");
        require(WeatherPhysics.wear(1,0,1000,281)==719&&WeatherPhysics.wear(0,0,719,10)==719,"battery wear once");
        for(int n=0;n<=5;n++)require(WeatherPhysics.bars(n*20,100)==n,"battery bars");
        require(Math.abs(TunerMatch.swr(TunerMatch.gamma(new TunerMatch.Z(100,0)))-2)<1e-10&&TunerMatch.swr(TunerMatch.gamma(new TunerMatch.Z(50,0)))==1,"analytic SWR loads");
        require(Math.abs(TunerMatch.gamma(new TunerMatch.Z(50,50))-Math.sqrt(.2))<1e-10,"complex load");
        var z=TunerMatch.impedance("gp",14200000,14200000,4,0,0);require(!z.equals(TunerMatch.impedance("gp",14200000,14200000,4,1,0))&&!z.equals(TunerMatch.impedance("gp",14200000,14200000,10,0,0)),"swr varies with individual conditions");
        require(TunerMatch.needle(1,2)>1&&TunerMatch.needle(1,2)<2,"needle eases monotonically");
        require(FrontPanels.ALL.keySet().equals(RadioCatalog.BY_ID.keySet().stream().filter(k->!k.contains(":")).collect(java.util.stream.Collectors.toSet())),"42 built-in reference fascias");
        var msgs=Ft8Messages.standard("k6abc","w1xyz","dm04",-12,false);
        require(msgs.equals(java.util.List.of("W1XYZ K6ABC DM04","W1XYZ K6ABC -12","W1XYZ K6ABC R-12","W1XYZ K6ABC RR73","W1XYZ K6ABC 73","CQ K6ABC DM04")),"FT8 Tx1–Tx6 order and call direction");
        require(msgs.stream().allMatch(Ft8Messages::standardText)&&!Ft8Messages.standardText("W1XYZ K6ABC +50"),"automatic text permits only standard generated frames");
        require(Ft8Messages.cq("CQ DX W1XYZ FN31").equals(new Ft8Messages.Cq("W1XYZ","FN31")),"select CQ with region and grid");
        require(Ft8Messages.standard("K6ABC","W1XYZ","",null,true).equals(java.util.List.of("","","","W1XYZ K6ABC RRR","W1XYZ K6ABC 73","")),"missing field stays unsendable; RRR selection");
        require(Ft8Messages.nextSlot(299)==300&&Ft8Messages.nextSlot(300)==600,"strictly next 15-second slot");
        var gson=new com.google.gson.Gson();
        require(gson.fromJson("{}",RadioServer.Config.class).autoReplyEnabled()
                &&gson.fromJson("{\"ft8AutoReply\":true}",RadioServer.Config.class).autoReplyEnabled()
                &&!gson.fromJson("{\"ft8AutoReply\":false}",RadioServer.Config.class).autoReplyEnabled(),
                "FT8 server defaults to on without overriding an explicit off");
        require(Ft8Preferences.autoEnabled(java.util.Set.of())
                &&Ft8Preferences.autoEnabled(java.util.Set.of("hamradio.ft8.auto"))
                &&!Ft8Preferences.autoEnabled(java.util.Set.of("hamradio.ft8.auto.off")),
                "FT8 player defaults to on and remembers an explicit opt-out");
        var ft=new Tuning(RadioCatalog.BY_ID.get("ic_7300"));ft.mode=RadioCatalog.Mode.FT8;
        var q=new RadioServer.Pending(600,msgs.getFirst(),ft.hz,ft.txHz(),true);
        require(!q.dueAt(599,ft,true)&&q.dueAt(600,ft,true)&&q.dueAt(640,ft,true)&&!q.dueAt(641,ft,true)&&!q.dueAt(600,ft,false),"FT8 sends only in the selected slot and only while automatic send is armed");
        ft.hz+=50;require(q.dueAt(600,ft,true),"50 Hz FT8 queue tolerance");ft.hz+=1;
        require(!q.dueAt(600,ft,true)&&q.reschedule(641).due()==900,"FT8 widened frequency and missed slot boundaries");ft.hz-=51;
        require(Ft8Messages.locator("fn20aa12").equals("FN20AA12")&&Ft8Messages.grid4("FN20aa").equals("FN20"),"full grid is stored and wire grid is four positions");
        require(Ft8Messages.locator("ZZ99")==null&&Ft8Messages.locator("FN20 aa")==null&&Ft8Messages.locator("").isEmpty(),"invalid and blank grids stay distinct");
        ft.grid="FN20AA12";
        require(Tuning.read(ft.tag(),RadioCatalog.BY_ID.get("ic_7300")).grid.equals("FN20AA12")&&legacy.grid.isEmpty(),"grid NBT updates and legacy defaults");
        require(Ft8Messages.validationError("CQ K6ABC").contains("标准")&&Ft8Messages.validationError("CQ K6ABC DM04\t").contains("非法"),"reject partial and control-character text");
        require(Ft8Messages.autoReply("K6ABC","",false,"CQ W1XYZ FN31",-12,false).equals("W1XYZ K6ABC -12"),"CQ response");
        require(Ft8Messages.autoReply("W1XYZ","",true,"W1XYZ K6ABC -12",-16,false).equals("K6ABC W1XYZ R-16"),"CQ caller chooses R-report");
        require(Ft8Messages.autoReply("K6ABC","W1XYZ",false,"K6ABC W1XYZ R-16",-12,true).equals("W1XYZ K6ABC RRR"),"reply with preferred acknowledgement");
        require(Ft8Messages.autoReply("W1XYZ","K6ABC",false,"W1XYZ K6ABC RRR",-12,false).equals("K6ABC W1XYZ 73"),"addressed sign-off");
        require(Ft8Messages.autoReply("W1XYZ","K6ABC",false,"W1XYZ K6ABC 73",-12,false).isEmpty()&&Ft8Messages.autoReply("W1XYZ","K6ABC",false,"W1XYZ M0ABC RR73",-12,false).isEmpty(),"no sign-off loop or response to a different peer");
        var a0=new net.minecraft.world.phys.Vec3(0,0,0);
        var ranged=WaveRange.clip(a0,new net.minecraft.world.phys.Vec3(4000,0,0),a0);
        require(ranged!=null&&ranged.end()==2048,"eye range reaches 2048 blocks");
        require(WaveRange.clip(new net.minecraft.world.phys.Vec3(2049,0,0),new net.minecraft.world.phys.Vec3(3000,0,0),a0)==null,"reject remote segment outside eye radius");
        require(WaveRange.clip(new net.minecraft.world.phys.Vec3(-3000,10,0),new net.minecraft.world.phys.Vec3(3000,10,0),a0)!=null,"retain remote segment passing through eye radius");
        var northAxis=new net.minecraft.world.phys.Vec3(0,0,-1);
        var noonLayers=SpaceWeather.at(6000,40);
        var flatYagi=new RadioServer.Site(a0,northAxis,"yagi",0,7_100_000);
        require(WaveView.emissionAxes(flatYagi).size()==1&&WaveView.prediction(flatYagi,noonLayers).axis().y==0,
            "horizontal fixed yagi does not inject an example launch angle");
        var yagiPose=new RotatorGeometry.Aim(115,28);
        var yagiAxis=RotatorControl.axis(yagiPose);
        var slopedYagi=new RadioServer.Site(a0,yagiAxis,"yagi",0,7_100_000,null,yagiPose);
        require(WaveView.sameRay(WaveView.emissionAxes(slopedYagi).getFirst(),WaveView.prediction(slopedYagi,noonLayers).axis()),
            "directional primary and sky prediction share the yaw and elevation");
        var nightLayers=SpaceWeather.at(18000,40);
        require(noonLayers.layer(SpaceWeather.Region.D).absorption()>nightLayers.layer(SpaceWeather.Region.D).absorption()
            &&noonLayers.layer(SpaceWeather.Region.F1).criticalMHz()>0&&nightLayers.layer(SpaceWeather.Region.F1).criticalMHz()==0
            &&nightLayers.layer(SpaceWeather.Region.F2).criticalMHz()>0,"D, E, F1 and F2 exhibit their own day-nightLayers behavior");
        require(RotatorPropagation.firstReturn(2,90,noonLayers).region()==SpaceWeather.Region.E
            &&RotatorPropagation.firstReturn(3.5,90,noonLayers).region()==SpaceWeather.Region.F1
            &&RotatorPropagation.firstReturn(6,90,noonLayers).region()==SpaceWeather.Region.F2,
            "ascending frequency crosses through lower layers before return");
        for(var antenna:AntennaGeometry.TYPES){
            var site=new RadioServer.Site(a0,yagiAxis,antenna,0,14_200_000,null,yagiPose);
            for(var axis:WaveView.emissionAxes(site)){
                var clipped=WaveRange.clip(site.pos(),site.pos().add(axis.normalize().scale(WaveRange.BLOCKS)),a0);
                require(clipped!=null&&Math.abs(clipped.end()-2048)<1e-8,"common wave range: "+antenna);
            }
        }
        for(String kind:java.util.List.of("gp","upright_v","inverted_v_160","horizontal_dipole")){
            long hz=kind.equals("inverted_v_160")?1_900_000:7_100_000;
            double pivot=FixedAiming.pivot(kind,hz);
            double lift=FixedAiming.height(kind,hz,yagiPose)-pivot;
            var feed=FixedAiming.raised(FixedAiming.localFeed(kind,hz),pivot,yagiPose,lift);
            var rod=AntennaGeometry.elements(kind,hz).getFirst();
            require(feed.equals(FixedAiming.raised(rod.a(),pivot,yagiPose,lift)),"radiator joins feed: "+kind);
            require(FixedAiming.clearance(kind,hz,yagiPose).stream().noneMatch(c->c.y()<0),"lower radiator clearance: "+kind);
        }
        var screen=new Tuning(RadioCatalog.BY_ID.get("ic_7760"));
        require(RadioDisplay.of("ic_7760",screen,false).equals(RadioDisplay.OFF)
            &&RadioDisplay.of("ic_7760",screen,true).secondary()==0,"off and single VFO screen states");
        screen.second=7_055_000;
        require(RadioDisplay.of("ic_7760",screen,true).secondary()==7_055_000
            &&RadioDisplay.frequency(145_500_025).equals(" 145.500025"),"independent VFO B and full MHz digits");
        var repeater=Tuning.read(new net.minecraft.nbt.CompoundTag(),RadioCatalog.BY_ID.get("repeater"));
        require(RadioDisplay.of("repeater",repeater,true).equals(new RadioDisplay(repeater.hz,repeater.txHz())),"repeater uses input and offset output");
        var aimed=FixedAiming.target(a0,new net.minecraft.world.phys.Vec3(100,100,0),0);
        require(Math.abs(aimed.az()-90)<1e-8&&Math.abs(aimed.el()-45)<1e-8&&FixedAiming.target(a0,a0,0)==null,"fixed coordinate aiming from feedpoint");
        require(FixedAiming.angles(Double.NaN,0)==null&&FixedAiming.angles(0,91)==null&&FixedAiming.angles(-90,0).az()==270,"fixed angle normalization and validation");
        var straight=FixedAiming.clearance("yagi",14_200_000,new RotatorGeometry.Aim(0,0));
        var tilted=FixedAiming.clearance("yagi",14_200_000,new RotatorGeometry.Aim(90,45));
        require(!straight.equals(tilted)&&tilted.contains(new AntennaGeometry.Cell(0,0,0)),"fixed head rotation changes clearance and retains the mast");
        require(!FixedAiming.supports(RotatorGeometry.KIND)&&FixedAiming.supports("uv_antenna")&&WeatherPhysics.integralProtection("uv_antenna")&&!WeatherPhysics.integralProtection("yagi"),"fixed controls and integral U/V protection");
        var eEvent=SpaceWeather.at(2*24_000L+6400,40);
        require(RotatorPropagation.sporadicE(50.2,1_600_000,eEvent)!=null&&RotatorPropagation.sporadicE(50.2,1_600_000,SpaceWeather.at(6400,40))==null,"6 m returns only at sufficient simulated sporadic E");
        require(eEvent.density(SpaceWeather.Region.D,0)==0&&eEvent.density(SpaceWeather.Region.E,1)>eEvent.density(SpaceWeather.Region.E,0),"solar slice shows light and dark sides");
        var noon=SpaceWeather.at(6_000,40);var night=SpaceWeather.at(18_000,40);
        require(noon.height()<night.height()&&noon.criticalMHz()>night.criticalMHz()&&noon.absorption()>night.absorption(),"day/night effects have expected direction");
        require(SpaceWeather.at(4*24_000L+4_250,40).absorption()>SpaceWeather.at(4_250,40).absorption()+20,"daylight flare absorption");
        require(SpaceWeather.at(21*24_000L+10_000,80).absorption()>SpaceWeather.at(21*24_000L+10_000,40).absorption(),"polar particle absorption");
        require(SpaceWeather.at(12*24_000L+22_500,40).event().contains("地磁暴"),"storm across a game day boundary");
        ft.hz+=1000;require(!q.dueAt(600,ft,true),"FT8 stale frequency cannot transmit");ft.hz-=1000;
        ft.mode=RadioCatalog.Mode.USB;require(!q.dueAt(600,ft,true),"FT8 stale mode cannot transmit");
        var ica=RadioCatalog.BY_ID.get("ic_7100");
        for(long f:new long[]{145_500_000,433_500_000}){
            var dualBand=new Tuning(ica);require(dualBand.direct(ica,f),"IC-7100 direct V/U: "+f);
            require(Tuning.read(dualBand.tag(),ica).hz==f,"IC-7100 persisted V/U: "+f);
            var band=RadioCatalog.band(f);
            require(RadioPorts.accepts(ica.id(),1,band,true)&&RadioPorts.accepts(ica.id(),1,band,false)&&!RadioPorts.accepts(ica.id(),0,band,true),"IC-7100 separates HF+6 and V/U ports");
            require(!new Tuning(RadioCatalog.BY_ID.get("ic_7300")).direct(RadioCatalog.BY_ID.get("ic_7300"),f),"HF-only front end rejects V/U");
            require(RadioTuners.limit(ica,true,f)==0,"no HF tuner on V/U");
        }
        require(RadioTuners.limit(ica,false,14_200_000)==0&&RadioTuners.limit(ica,true,14_200_000)>0&&RadioTuners.limit(RadioCatalog.BY_ID.get("ic_7300"),false,14_200_000)>0,"external and internal tuner distinction");
        require(Math.abs(RadioPhysics.dishGain(Math.cos(Math.PI/8))-RadioPhysics.dishGain(1)+10*Math.log10(2))<1e-9,"45-degree full half-power width");
        var dual=RadioCatalog.BY_ID.get("th_d72a");var ab=new Tuning(dual);ab.setB(437800000,RadioCatalog.Mode.FM);
        require(ab.watches().size()==2&&ab.watching(dual.home())&&ab.watching(437800000),"dual watch monitors both channels");
        ab.select(true);require(ab.currentHz()==437800000&&ab.rxHz()==437800000&&ab.txHz()==437800000,"A/B operates the stored second channel");
        ab.select(false);require(ab.currentHz()==dual.home()&&ab.watches().size()==2,"A/B switches back and keeps both watched");
        ab.enterB();require(ab.hz==437800000&&!ab.hasB(),"channel B borrows the single-channel controls");ab.leaveB();
        require(ab.hz==dual.home()&&ab.second==437800000&&ab.hasB()&&ab.currentHz()==dual.home(),"leaving channel B restores both");
        ab.select(true);ab.enterB();ab.direct(dual,439500000);ab.leaveB();
        require(ab.second==439500000&&ab.currentHz()==439500000&&ab.hz==dual.home()&&ab.hasB(),"edits made on channel B are kept, A untouched");
        ab.setB(437800000,RadioCatalog.Mode.FM);ab.select(true);require(Tuning.read(ab.tag(),dual).currentHz()==437800000,"selected channel persists");
        ab.swap();require(ab.hz==437800000&&ab.second==dual.home(),"swap keeps both channels");
        for(var sat:SatelliteService.CATALOG)if(sat.id()==7530||sat.id()==24278){
            require(sat.invert()&&sat.supportsTx(RadioCatalog.Mode.LSB)&&sat.supportsRx(RadioCatalog.Mode.LSB,RadioCatalog.Mode.USB)&&!sat.supportsTx(RadioCatalog.Mode.FM),"linear mode "+sat.name());
            require(sat.acceptsUplink(sat.up()-sat.width())&&sat.acceptsUplink(sat.up()+sat.width())&&!sat.acceptsUplink(sat.up()+sat.width()+1),"linear range boundaries "+sat.name());
            require(sat.translated(sat.up()+1000)==sat.down()-1000&&sat.translated(sat.up()-1000)==sat.down()+1000,"inverting offset "+sat.name());
            if(sat.id()==24278)require(sat.up()-sat.width()==145900000&&sat.up()+sat.width()==146000000&&sat.translated(145900000)==435900000&&sat.translated(146000000)==435800000,"FO-29 full passband");
        }
        var testOrbit=new radio.orbit.Orbit("1 00005U 58002B   00179.78495062  .00000023  00000-0  28098-4 0  4753","2 00005  34.2682 348.7242 1859667 331.7664  19.3264 10.82419157413667",5);
        double[] rv=testOrbit.position(0);require(rv!=null&&Math.abs(rv[0]-7022.4653)<.01&&Math.abs(rv[1]+1400.0830)<.01,"Vallado TEME example at epoch");
        require(!testOrbit.fresh(testOrbit.epoch()+8L*86400),"stale elements rejected");
        var sky=testOrbit.passes(testOrbit.epoch(),new radio.orbit.Orbit.Observer(39.9,116.4,0));require(sky.size()==30&&sky.stream().allMatch(pass->pass.rise()<=pass.peak()&&pass.peak()<=pass.set()&&pass.max()>0),"pass list geometry");
        var aim=new RotatorGeometry.Aim(359.8,35);var request=new RotatorGeometry.Aim(1,70);var turn=aim.toward(request);
        require(turn.az()<1&&turn.az()>0&&turn.el()>35&&turn.el()<=35+RotatorGeometry.TILT+.000001,"cross north at bounded speeds");
        for(int i=0;i<1000;i++)turn=turn.toward(request);require(turn.equals(request),"no perpetual movement around target");
        var east=new RotatorGeometry.Aim(90,0).axis();var zenith=new RotatorGeometry.Aim(235,90).axis();
        require(Math.abs(east.x()-1)<1e-12&&Math.abs(east.z())<1e-12&&Math.abs(zenith.y()-1)<1e-12,"north/east/up axes match render transforms");
        long h20=14_200_000, v2=145_500_000;
        var horizon=RotatorGeometry.cells(h20,new RotatorGeometry.Aim(0,0));var zenithCells=RotatorGeometry.cells(h20,new RotatorGeometry.Aim(0,90));
        require(!horizon.equals(zenithCells)&&zenithCells.stream().noneMatch(c->c.y()<0),"pose-dependent obstruction and mast clearance");
        for(long f:new long[]{3_500_000,h20,v2})for(var pose:java.util.List.of(new RotatorGeometry.Aim(0,0),new RotatorGeometry.Aim(37,68),new RotatorGeometry.Aim(359,93))){
            var beam=RotatorGeometry.elements(f).getFirst();
            var back=pose.transform(beam.a());var front=pose.transform(beam.b());
            require(Math.abs(back.x()+front.x())<1e-9&&Math.abs(back.y()+front.y())<1e-9&&Math.abs(back.z()+front.z())<1e-9,"beam midpoint remains at the pivot");
            var exact=new java.util.LinkedHashSet<AntennaGeometry.Cell>();double raised=RotatorGeometry.pivot(f,pose);
            for(int y=0;y<=(int)Math.floor(raised+.18);y++)exact.add(new AntennaGeometry.Cell(0,y,0));
            for(var rod:RotatorGeometry.elements(f)){
                var a=pose.transform(rod.a());var b=pose.transform(rod.b());
                AntennaGeometry.addCells(exact,new AntennaGeometry.Rod(new AntennaGeometry.Point(a.x(),a.y()+raised,a.z()),new AntennaGeometry.Point(b.x(),b.y()+raised,b.z()),rod.width(),rod.material()),0);
            }
            require(exact.equals(RotatorGeometry.cells(f,pose)),"thin swept-cell lookup agrees with slab volume");
        }
        var collision=zenithCells.stream().filter(c->!horizon.contains(c)).findFirst().orElseThrow();
        require(AntennaGeometry.blocked(zenithCells,collision::equals).equals(collision)&&AntennaGeometry.blocked(horizon,collision::equals)==null,"obstacle blocks only the intersecting tilt");
        for(var sat:SatelliteService.CATALOG){var up=RadioCatalog.band(sat.up());var down=RadioCatalog.band(sat.down());require(RadioCatalog.antennaTuned(RotatorGeometry.KIND,RadioCatalog.band(v2),up)&&RadioCatalog.antennaTuned(RotatorGeometry.KIND,RadioCatalog.band(v2),down),"current satellite bands and dual band fit "+sat.name());}
        require(RotatorGeometry.elements(h20).stream().filter(e->e.material().equals("silver")).count()==3&&RotatorGeometry.elements(v2).size()==7,"HF three elements and separate V/U arrays");
        require(!RotatorControl.above(0)&&!RotatorControl.above(-.001)&&RotatorControl.above(.001),"stop at horizon");
        // EXHAM 3.6.0：极光路径与探空轨迹确定性
        AuroraService.forTest(true);
        var vA=new net.minecraft.world.phys.Vec3(0,64,0);
        var vB=new net.minecraft.world.phys.Vec3(1800,64,900);
        var aur=RadioSky.aurora(145.5,vA,vB,1.0,net.minecraft.world.level.material.MapColor.NONE==null?null:null);
        require(aur!=null&&aur.kind().equals("aurora"),"aurora path appears for VHF while active");
        AuroraService.forTest(false);
        require(RadioSky.aurora(145.5,vA,vB,1.0,null)==null,"aurora path absent while inactive");
        var s1=Radiosonde.sounderPosFor(new Radiosonde.Sounder(java.util.UUID.randomUUID(),"SONDE-1","minecraft:overworld",1000,10,64,10,false),2000);
        var s2=Radiosonde.sounderPosFor(new Radiosonde.Sounder(java.util.UUID.randomUUID(),"SONDE-1","minecraft:overworld",1000,10,64,10,false),2000);
        require(s1.getX()==s2.getX()&&s1.getZ()==s2.getZ(),"radiosonde trajectory deterministic");
        require(Radiosonde.altitude(1800)>200&&Radiosonde.altitude(2400)==256&&Radiosonde.altitude(12000)==0,"radiosonde ascent/cruise/landing profile");
        var rotPersist=new RotatorControl();
        rotPersist.mode=RotatorControl.Mode.MOON;rotPersist.target=new RotatorGeometry.Aim(123.4,45.6);rotPersist.satellite=42;
        var rotRestored=new RotatorControl();rotRestored.load(rotPersist.tag());
        require(rotRestored.mode==RotatorControl.Mode.MOON&&rotRestored.satellite==42&&Math.abs(rotRestored.target.az()-123.4)<1e-9&&Math.abs(rotRestored.target.el()-45.6)<1e-9,"rotator tracking mode, target and satellite survive save/load");
        var rotSky=new RotatorControl();rotSky.mode=RotatorControl.Mode.SKY;rotSky.target=new RotatorGeometry.Aim(10,20);rotSky.destination=new net.minecraft.core.BlockPos(1,2,3);
        var rotSky2=new RotatorControl();rotSky2.load(rotSky.tag());
        require(rotSky2.mode==RotatorControl.Mode.SKY&&rotSky2.destination!=null&&rotSky2.destination.getX()==1&&rotSky2.destination.getZ()==3&&!rotSky2.pathAvailable,"rotator sky/ground destination persisted and path recomputation forced");
        var rotLegacy=new RotatorControl();rotLegacy.load(new net.minecraft.nbt.CompoundTag());
        require(rotLegacy.mode==RotatorControl.Mode.MANUAL&&Math.abs(rotLegacy.actual.az()-0)<1e-9&&rotLegacy.status.equals("已到位"),"legacy rotator tag without mode key defaults to manual");
        var skyPath=RotatorPropagation.solve(7.1,850_000,true,false);
        require(skyPath!=null&&Math.abs(RotatorPropagation.landing(7.1,skyPath.el(),true,false)-850_000)<.1,"automatic target angle and manual sky landing agree");
        require(RotatorPropagation.landing(7.1,skyPath.el()+8,true,false)<850_000&&RotatorPropagation.focus(1)>RotatorPropagation.focus(.45)+20,"tilt changes sky footprint and gain");
        require(RotatorPropagation.solve(28,120_000,false,false)==null&&RotatorPropagation.solve(145,850_000,true,false)==null,"cannot use a nonexistent path");
        require(RotatorPropagation.groundLoss(7.1,50_000,false)>RotatorPropagation.groundLoss(7.1,50_000,true),"surface-specific attenuation");
        IonolayerSelfTest.run();
        RealismSelfTest.run();
        EmeAntennaSelfTest.run();
        Propagation32SelfTest.run();
        radio.aprs.AprsSelfTest.run();
        var packet=radio.aprs.Ax25.Address.parse("N0ABC-2");
        var message=new radio.aprs.Ax25.Frame(radio.aprs.Ax25.Address.parse("APRS"),packet,java.util.List.of(),"测试 [32,64]".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var bits=radio.aprs.Ax25.encode(message);
        for(var profile:radio.aprs.Afsk.Profile.values()){
            var pcm=radio.aprs.Afsk.modulate(bits,profile);for(int i=0;i<pcm.length;i++)pcm[i]=Packets.decode(Packets.encode(pcm[i]));
            var received=radio.aprs.Afsk.demodulate(pcm,profile,bits.length);
            require(received!=null&&java.util.Arrays.equals(received.info(),message.info()),"APRS survives the existing game PCM codec "+profile);
        }
        require(RadioCatalog.BY_ID.get("ic_7300").allowed(10_147_600,RadioCatalog.Mode.APRS)&&!RadioCatalog.BY_ID.get("ic_7300").allowed(14_200_000,RadioCatalog.Mode.APRS),"HF APRS data mode is confined to the assigned channel");
        AudioSelfTest.run();
        EnergySelfTest.run();
        Hotfix352SelfTest.run();
        System.out.println("Ham Radio logic checks passed");
    }
}
