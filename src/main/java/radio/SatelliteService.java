package radio;

import radio.orbit.Orbit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.io.InputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

final class SatelliteService {
    record Sat(int id,String name,long up,long down,int tone,String note,int width,String txMode,String rxMode,boolean invert,boolean sunlightOnly) {
        Sat(int id,String name,long up,long down,int tone,String note){this(id,name,up,down,tone,note,0,"FM","FM",false,false);}
        boolean acceptsUplink(long frequency){return frequency>=up-Math.max(width,1000)&&frequency<=up+Math.max(width,1000);}
        long translated(long frequency){return down+(width==0?0:(invert?-1:1)*(frequency-up));}
        boolean supportsTx(RadioCatalog.Mode m){return width==0?m.fm():txMode.equals(m.name())||m==RadioCatalog.Mode.CW;}
        boolean supportsRx(RadioCatalog.Mode tx,RadioCatalog.Mode mode){return width==0?mode.fm():tx==RadioCatalog.Mode.CW?mode==tx:rxMode.equals(mode.name());}
    }
    static final List<Sat> CATALOG=List.of(
        new Sat(25544,"ISS (ARISS)",145990000,437800000,670,"FM  67.0 Hz；按任务间歇运行"),
        new Sat(27607,"SO-50 (SaudiSat-1C)",145850000,436795000,670,"FM  67.0 Hz；现实台须开启定时器"),
        new Sat(61781,"AO-123 (ASRTU-1)",145850000,435400000,670,"FM  67.0 Hz；现实状态以 AMSAT 报告为准"),
        new Sat(7530,"AO-7 B (OSCAR 7)",432150000,145950000,0,"1974 年  反相线性 LSB→USB；只在阳照，A/B 间歇切换",25000,"LSB","USB",true,true),
        new Sat(24278,"FO-29 (JAS-2)",145950000,435850000,0,"1996 年  反相线性 LSB→USB；现实按计划间歇开启",50000,"LSB","USB",true,false),
        new Sat(39444,"AO-73 (FUNcube-1)",435140000,145960000,0,"LSB→USB；现实常在食区开启，关注状态报告",10000,"LSB","USB",true,false),
        new Sat(43803,"JO-97 (JY1Sat)",435110000,145865000,0,"LSB→USB；实际状态以报告为准",10000,"LSB","USB",true,false),
        new Sat(44909,"RS-44",145965000,435640000,0,"LSB→USB；实际状态以报告为准",30000,"LSB","USB",true,false),
        new Sat(101101,"SO-131 (UNNE-1B)",145925000,436888000,0,"FM  无亚音；现实遥测可能覆盖下行"));
    static Orbit.Observer point=new Orbit.Observer(39.9042,116.4074,.044);
    static boolean samplePoint=true;
    static boolean allowCustomTail=true;
    static final ConcurrentMap<Integer,Orbit> orbits=new ConcurrentHashMap<>();
    static final Map<UUID,Integer> selected=new HashMap<>(), browsing=new HashMap<>();
    static final Map<UUID,Long> listening=new HashMap<>(), lastRequest=new HashMap<>();
    static final ConcurrentMap<Integer,List<Orbit.Pass>> passes=new ConcurrentHashMap<>();
    static final ConcurrentMap<Integer,Long> passEpoch=new ConcurrentHashMap<>();
    static ExecutorService worker;
    static volatile boolean refreshing;
    static long nextRefresh;
    static long utc(){return Instant.now().getEpochSecond();}
    static void configure(Double lat,Double lon,Double metres,Boolean tail){
        allowCustomTail=!Boolean.FALSE.equals(tail);
        if(lat!=null&&lon!=null&&Math.abs(lat)<=90&&Math.abs(lon)<=180){point=new Orbit.Observer(lat,lon,metres!=null&&Double.isFinite(metres)?Math.clamp(metres,-1000,25000)/1000:0);samplePoint=false;}
    }
    /** 世界原点 (0,0) 是北京（39.9042°N 116.4074°E），1 格 = 1 米，+z 向南、+x 向东。 */
    static void atWorld(double x,double z,double y){
        double lat=39.9042+z/111320.0,lon=116.4074+x/(111320.0*Math.cos(Math.toRadians(39.9042)));
        if(lon>180)lon-=360;if(lon<-180)lon+=360;
        point=new Orbit.Observer(Math.clamp(lat,-89.9,89.9),lon,Math.clamp(y,0,25000)/1000);samplePoint=false;
    }
    static void start(){stop();worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"hamradio-orbit");t.setDaemon(true);return t;});nextRefresh=0;}
    static void stop(){if(worker!=null){worker.shutdownNow();worker=null;}selected.clear();browsing.clear();listening.clear();lastRequest.clear();orbits.clear();passes.clear();passEpoch.clear();refreshing=false;UPLINK_MEMO.clear();}
    static void disconnect(UUID p){selected.remove(p);browsing.remove(p);listening.remove(p);lastRequest.remove(p);}
    static void refresh(long now){
        if(worker==null||refreshing||now<nextRefresh)return;nextRefresh=now+3600;refreshing=true;worker.submit(()->{try{
            Path cache=FabricLoader.getInstance().getConfigDir().resolve("hamradio-orbit-cache");
            HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
            for(Sat s:CATALOG){String suffix=s.id>99999?".json":".tle";Path file=cache.resolve(s.id+suffix);
                try(var in=SatelliteService.class.getResourceAsStream("/assets/hamradio/orbits/"+s.id+suffix)){if(in!=null)update(s,new String(in.readNBytes(8192),StandardCharsets.US_ASCII),now);}catch(Exception ignored){}
                try{if(Files.isRegularFile(file)&&Files.size(file)<8192)update(s,Files.readString(file),now);}catch(Exception ignored){}
                try{var req=HttpRequest.newBuilder(URI.create("https://celestrak.org/NORAD/elements/gp.php?CATNR="+s.id+"&FORMAT="+(s.id>99999?"JSON":"TLE"))).timeout(Duration.ofSeconds(12)).header("User-Agent","HamRadio-Minecraft/1.2 orbital-element cache").build();
                    var resp=http.send(req,HttpResponse.BodyHandlers.ofInputStream());try(var in=resp.body()){if(resp.statusCode()==200){byte[] b=readTimed(in);if(b.length<8193&&update(s,new String(b,StandardCharsets.US_ASCII),now)){Files.createDirectories(cache);Files.write(file,b);}}}
                }catch(InterruptedException x){Thread.currentThread().interrupt();return;}catch(Exception ignored){}
                Orbit orbit=orbits.get(s.id);if(orbit!=null&&orbit.fresh(now)){passes.put(s.id,orbit.passes(now,point));passEpoch.put(s.id,now);}
            }
        }finally{refreshing=false;}});
    }
    private static byte[] readTimed(InputStream stream) throws Exception {
        var task=new FutureTask<byte[]>(()->stream.readNBytes(8193));Thread.ofVirtual().start(task);
        try{return task.get(10,TimeUnit.SECONDS);}finally{task.cancel(true);}
    }
    static boolean update(Sat s,String raw,long now){
        if(s.id>99999){
            var arr=com.google.gson.JsonParser.parseString(raw).getAsJsonArray();if(arr.size()!=1)return false;var j=arr.get(0).getAsJsonObject();if(j.get("NORAD_CAT_ID").getAsInt()!=s.id)return false;
            var epoch=java.time.LocalDateTime.parse(j.get("EPOCH").getAsString().replaceFirst("Z$","")).toInstant(ZoneOffset.UTC);
            var o=Orbit.omm(s.id,epoch,num(j,"MEAN_MOTION"),num(j,"ECCENTRICITY"),num(j,"INCLINATION"),num(j,"RA_OF_ASC_NODE"),num(j,"ARG_OF_PERICENTER"),num(j,"MEAN_ANOMALY"),num(j,"BSTAR"),num(j,"MEAN_MOTION_DOT"),num(j,"MEAN_MOTION_DDOT"));
            return retain(s,o,now);
        }
        String[] line=raw.strip().split("\\R");for(int i=0;i+1<line.length;i++)if(line[i].startsWith("1 ")&&line[i+1].startsWith("2 ")){
            Orbit o=new Orbit(line[i],line[i+1],s.id);return retain(s,o,now);}return false;
    }
    private static double num(com.google.gson.JsonObject j,String k){return j.get(k).getAsDouble();}
    private static boolean retain(Sat s,Orbit o,long now){if(!o.fresh(now)||o.km(now)==null)return false;Orbit prev=orbits.get(s.id);if(prev==null||o.epoch()>=prev.epoch())orbits.put(s.id,o);return prev==null||o.epoch()>=prev.epoch();}
    static boolean holding(ServerPlayer p){return p.getOffhandItem().is(HamRadio.ITEMS.get("personal_panel"))&&p.getMainHandItem().getItem() instanceof GearItems.Handheld;}
    static boolean panel(ServerPlayer p){return p.getMainHandItem().is(HamRadio.ITEMS.get("personal_panel"))||p.getOffhandItem().is(HamRadio.ITEMS.get("personal_panel"));}
    static double latitude(){return point.lat();}
    static double longitude(){return point.lon();}
    static Orbit.Look look(int id,long t){Orbit o=orbits.get(id);return o==null||!o.fresh(t)?null:o.look(t,point);}
    static Vec3 direction(Orbit.Look l){double a=Math.toRadians(l.az()),e=Math.toRadians(l.el());return new Vec3(Math.sin(a)*Math.cos(e),Math.sin(e),-Math.cos(a)*Math.cos(e));}
    static Orbit.Look track(ServerPlayer p){if(!holding(p))return null;var l=look(selected.getOrDefault(p.getUUID(),0),utc());return l!=null&&l.el()>0?l:null;}
    static boolean control(ServerPlayer p,Packets.Control c){
        if(!c.op().startsWith("sat_"))return false;
        var id=p.getUUID();atWorld(p.getX(),p.getZ(),p.getY());if(c.op().equals("sat_close")){listening.remove(id);return true;}
        if(!panel(p)||p.isSpectator())return true;long t=p.level().getGameTime();if(t-lastRequest.getOrDefault(id,-100L)<4)return true;lastRequest.put(id,t);
        if(c.op().equals("sat_heartbeat"))listening.put(id,t+65);
        else if(c.op().equals("sat_cancel")){int prev=selected.getOrDefault(id,0);selected.remove(id);sendTrack(p,null);satelliteAutoTuneCancel(p,prev);}
        else if(c.op().equals("sat_browse")||c.op().equals("sat_select")){
            int n;try{n=Integer.parseInt(c.arg());}catch(NumberFormatException e){return true;}
            if(CATALOG.stream().noneMatch(s->s.id==n))return true;browsing.put(id,n);
            if(c.op().equals("sat_select")){Orbit.Look l=look(n,utc());if(!holding(p))AntennaPlacement.red(p,"副手持个人面板、主手持手台后可选中卫星。");else if(l==null||l.el()<=0)AntennaPlacement.red(p,l==null?"公开轨道数据缺失或已过期。":"卫星在地平线以下，不能追踪。");else{selected.put(id,n);sendTrack(p,l);satelliteAutoTuneNow(p,n);}}
        }
        send(p,"personal");return true;
    }
    static void open(ServerPlayer p){if(!p.isSpectator()){listening.put(p.getUUID(),p.level().getGameTime()+65);send(p,"personal_open");}}
    static void tick(ServerPlayer p){
        long t=p.level().getGameTime();if(t%10==0&&selected.containsKey(p.getUUID())){var l=track(p);if(l==null)selected.remove(p.getUUID());sendTrack(p,l);}
        if(t%20==0&&listening.getOrDefault(p.getUUID(),0L)>t&&panel(p))send(p,"personal");
    }
    static void sendTrack(ServerPlayer p,Orbit.Look l){if(ServerPlayNetworking.canSend(p,Packets.State.TYPE))ServerPlayNetworking.send(p,new Packets.State("sky",RadioServer.JSON.toJson(l)));}
    static void send(ServerPlayer p,String op){
        if(!ServerPlayNetworking.canSend(p,Packets.State.TYPE))return;UUID id=p.getUUID();int n=browsing.getOrDefault(id,CATALOG.getFirst().id);long now=utc();var l=look(n,now);Orbit o=orbits.get(n);Map<String,Object> m=new LinkedHashMap<>();
        var weather=SpaceWeather.at(p.level());
        m.put("events",(p.level().isThundering()?"雷暴  ":p.level().isRaining()?"降雨  ":"晴朗  ")+weather.event());
        long clock=p.level().getDefaultClockTime();
        var meteors=MeteorService.feed(p.level());
        if(p.level().dimension().equals(net.minecraft.world.level.Level.OVERWORLD)){
            if(Meteors.showerNight(clock))m.put("meteorEvent","流星雨");
            else if(meteors.trails().stream().anyMatch(t->t.alive(clock)))m.put("meteorEvent","零星流星");
        }
        m.put("hf",radio.propagation.HfForecast.of(weather,RadioCatalog.bands,System.currentTimeMillis()/1000));
        m.put("ionoClock",clock);
        m.put("ionoScale",RadioCatalog.distanceScale);
        m.put("ionosphere",String.format(java.util.Locale.ROOT,"F2 层虚高 %.0f km  垂直临界频率 %.2f MHz",weather.height()/1000,weather.criticalMHz()));
        m.put("catalog",CATALOG);m.put("view",n);
        boolean auto=Tuning.defaultSatDopplerAuto;if(p.getMainHandItem().getItem() instanceof GearItems.Handheld hm)auto=Tuning.read(GearItems.data(p.getMainHandItem()),hm.model).satDopplerAuto;m.put("satAuto",auto);
        final int viewId=n;
        var vl=look(n,now);long rrate=(look(n,now+1)!=null&&look(n,now-1)!=null)?Math.round((look(n,now+1).range()-look(n,now-1).range())*500):0;
        Sat vs=CATALOG.stream().filter(cs->cs.id==viewId).findFirst().orElse(CATALOG.getFirst());
        m.put("satRxDopplerHz",downlinkShiftHz(rrate,vs.down()));m.put("selected",selected.getOrDefault(id,0));m.put("now",now);m.put("look",l);m.put("epoch",o==null?0:o.epoch());m.put("sample",samplePoint);m.put("lat",point.lat());m.put("lon",point.lon());m.put("passes",l==null?List.of():passes.getOrDefault(n,List.of()).stream().filter(x->x.set()>now).limit(20).toList());
        String json=RadioServer.JSON.toJson(m);
        if(json.length()<=Packets.STATE_JSON_MAX)ServerPlayNetworking.send(p,new Packets.State(op,json));
    }
    private static final double C_LIGHT=299792458.0;
    private static final TickMemo<List<SatUp>> UPLINK_MEMO=new TickMemo<>(0,4096);

    /** Doppler shift (Hz) seen by the satellite for a ground signal transmitted at upHz; positive = higher frequency at satellite. */
    public static double uplinkShiftHz(double rangeRateMps,double upHz){return -rangeRateMps*upHz/C_LIGHT;}
    /** Doppler shift (Hz) seen by the ground receiver on a satellite signal transmitted at downHz; positive = higher received frequency. */
    public static double downlinkShiftHz(double rangeRateMps,double downHz){return -rangeRateMps*downHz/C_LIGHT;}
    /** Ground transmit pre-compensation frequency offset (Hz) that makes the satellite receive exactly the nominal uplink. */
    public static double uplinkPrecompHz(double rangeRateMps,double upHz){return -uplinkShiftHz(rangeRateMps,upHz);}
    /** Ground receive VFO frequency (Hz) that exactly tracks the Doppler-shifted downlink when base is nominal. */
    public static long rxTuneHz(long nominalDownHz,double rangeRateMps){return Math.round(nominalDownHz+downlinkShiftHz(rangeRateMps,nominalDownHz));}
    public static long txTuneHz(long nominalUpHz,double rangeRateMps){return Math.round(nominalUpHz+uplinkPrecompHz(rangeRateMps,nominalUpHz));}

    static double rangeRateMps(int satId,long now){
        var a=look(satId,now-1);var b=look(satId,now+1);
        if(a==null||b==null)return 0;
        return (b.range()-a.range())*500.0;
    }

    /**
     * Frequency-selective loss (dB) caused by Doppler detuning relative to the receiver's IF filter.
     * Wide FM tolerates several kHz of offset; SSB and CW roll off steeply outside their passband.
     */
    public static double detuneLossDb(double detuneHz,RadioCatalog.Mode mode,int effectiveBwHz){
        double halfBw=Math.max(30.0,effectiveBwHz*0.5);
        double x=Math.abs(detuneHz)/halfBw;
        if(x<1e-6)return 0;
        if(mode==RadioCatalog.Mode.FM||mode==RadioCatalog.Mode.NFM)
            return x<=0.5?2.0*x*x:0.5+18.0*Math.pow(x-0.5,1.5);
        if(mode==RadioCatalog.Mode.AM)return x<=0.4?2.5*x*x:0.4+22.0*Math.pow(x-0.4,1.5);
        if(x<=0.35)return 1.2*x*x;
        return 0.15+28.0*Math.pow(x-0.35,1.45);
    }

    static RadioCatalog.Mode rxModeFor(Sat s,RadioCatalog.Model m){
        RadioCatalog.Mode pref=s.width()==0?RadioCatalog.Mode.FM:RadioCatalog.Mode.valueOf(s.rxMode());
        if(m.allowed(s.down(),pref))return pref;
        for(var alt:new RadioCatalog.Mode[]{RadioCatalog.Mode.NFM,RadioCatalog.Mode.FM,RadioCatalog.Mode.USB,RadioCatalog.Mode.LSB,RadioCatalog.Mode.CW}){
            if(!m.allowed(s.down(),alt))continue;
            if(s.width()==0||alt==RadioCatalog.Mode.USB||alt==RadioCatalog.Mode.LSB||alt==RadioCatalog.Mode.CW)return alt;
        }
        return m.initial();
    }
    static RadioCatalog.Mode txModeFor(Sat s,RadioCatalog.Model m){
        RadioCatalog.Mode pref=s.width()==0?RadioCatalog.Mode.FM:RadioCatalog.Mode.valueOf(s.txMode());
        if(m.allowed(s.up(),pref))return pref;
        for(var alt:new RadioCatalog.Mode[]{RadioCatalog.Mode.FM,RadioCatalog.Mode.USB,RadioCatalog.Mode.CW,RadioCatalog.Mode.NFM})if(m.allowed(s.up(),alt))return alt;
        return m.initial();
    }

    record SatUp(Sat sat,Orbit.Look look,long fAtSat,double rateMps,double upLinkDbm,double fArriveNominalHz,double downShiftHz){}

    private static double uplinkPassbandPenalty(Sat s,long fAtSat){
        if(s.width()==0){
            double off=Math.abs(fAtSat-s.up());
            if(off>14_000)return Double.NaN;
            return off<=3_500?0:Math.min(28.0,(off-3_500)/1_000.0*2.5);
        }
        if(fAtSat<s.up()-s.width()||fAtSat>s.up()+s.width())return Double.NaN;
        double edge=(Math.abs(fAtSat-s.up())/Math.max(1.0,s.width()))/0.85;
        return edge>1.0?Math.min(6.0,(edge-1.0)*12.0):0;
    }

    /** One entry per satellite currently accepting this transmitter's uplink, computed once per game tick. */
    static List<SatUp> uplinksFor(RadioServer.Endpoint tx,RadioServer.Site src,long txFreq,RadioCatalog.Mode txMode,int tone,double watts){
        if(src==null)return List.of();
        long now=utc(),gameTick=tx.level().getGameTime();
        String key="up|"+tx.player().getUUID()+"|"+txFreq+"|"+txMode+"|"+tone+"|"+watts+"|"+src.ant()+"|"+src.polarMode()+"|"+src.direction()+"|"+Math.round(src.pos().x)+"|"+Math.round(src.pos().y)+"|"+Math.round(src.pos().z);
        return UPLINK_MEMO.compute(gameTick,key,()->{
            var out=new ArrayList<SatUp>();
            for(Sat s:CATALOG){
                if(!s.supportsTx(txMode))continue;
                if(s.tone!=0&&tone!=2000+s.tone)continue;
                var l=look(s.id(),now);
                if(l==null||!RotatorControl.above(l.el()))continue;
                Orbit o=orbits.get(s.id());
                if(s.sunlightOnly&&(o==null||!o.sunlight(now)))continue;
                double rate=rangeRateMps(s.id(),now);
                long fAtSat=Math.round(txFreq+uplinkShiftHz(rate,txFreq));
                double pen=uplinkPassbandPenalty(s,fAtSat);
                if(!Double.isFinite(pen))continue;
                Vec3 to=direction(l);
                double gainA=src.gain(to)-RadioPhysics.coax(s.up()/1e6,src.coax());
                double upLink=RadioPhysics.wattsDbm(Math.max(0.1,watts))+gainA+4-RadioPhysics.freeSpace(s.up()/1e6,Math.max(1,l.range()*1000))+27-pen;
                double fOutSat=s.width()==0?s.down():s.translated(fAtSat);
                double dShift=downlinkShiftHz(rate,fOutSat);
                out.add(new SatUp(s,l,fAtSat,rate,upLink,fOutSat+dShift,dShift));
            }
            return List.copyOf(out);
        });
    }

    record SatEval(long satId,double signalDbm,double detuneHz,double offsetHz,double fArriveHz,double downShiftHz,Orbit.Look look){}

    static int trackingKey(RadioServer.Endpoint tx,RadioServer.Site site){
        if(site.rotator()!=null){var r=site.rotator();return r.mode==RotatorControl.Mode.SATELLITE?r.satellite:0;}
        return holding(tx.player())?selected.getOrDefault(tx.player().getUUID(),0):0;
    }
    static long audioCarrier(RadioServer.Endpoint tx,RadioServer.Site src){
        int key=trackingKey(tx,src);
        for(var sat:CATALOG)if(sat.id==key)return sat.translated(tx.t().txHz());
        return tx.t().txHz();
    }
    static double audioDoppler(RadioServer.Endpoint tx,RadioServer.Site src,RadioServer.Site dst,long hz){
        return downlinkShiftHz(rangeRateMps(trackingKey(tx,src),utc()),hz);
    }
    static double satelliteSignal(RadioServer.Endpoint tx,RadioServer.Endpoint rx){
        return satelliteSignal(tx,rx,rx.t().rxHz(),rx.t().rxMode());
    }
    static double satelliteSignal(RadioServer.Endpoint tx,RadioServer.Endpoint rx,long rxHz,RadioCatalog.Mode rxMode){
        var dst=rx.site(rxHz);if(dst==null)return -250;
        var ev=evaluateBest(tx,rx,dst,rxHz,rxMode,rx.t().bandwidthFor(rxMode));
        return ev==null?-250:ev.signalDbm();
    }

    static SatEval evaluateBest(RadioServer.Endpoint tx,RadioServer.Endpoint rx,RadioServer.Site dst,long rxHz,RadioCatalog.Mode rxMode,int effectiveBw){
        var src=tx.site(tx.t().txHz(),true);if(src==null||dst==null)return null;
        var ups=uplinksFor(tx,src,tx.t().txHz(),tx.t().currentMode(),tx.t().currentTone(),tx.watts());
        return evaluateWithUplinks(ups,dst,rxHz,rxMode,effectiveBw);
    }

    static SatEval evaluateWithUplinks(List<SatUp> ups,RadioServer.Site dst,long rxHz,RadioCatalog.Mode rxMode,int effectiveBw){
        if(dst==null||ups==null||ups.isEmpty())return null;
        SatEval best=null;
        for(var u:ups){
            Sat s=u.sat();
            boolean modeOk=s.width()==0?rxMode.fm():rxMode.name().equals(s.rxMode())||rxMode==RadioCatalog.Mode.CW;
            if(!modeOk)continue;
            Vec3 to=direction(u.look());
            double gainB=dst.gain(to)-RadioPhysics.coax(s.down()/1e6,dst.coax());
            double down=36+gainB-RadioPhysics.freeSpace(s.down()/1e6,Math.max(1,u.look().range()*1000))+27;
            double fArrive=u.fArriveNominalHz();
            double detune=fArrive-rxHz;
            double loss=detuneLossDb(detune,rxMode,effectiveBw);
            double signal=Math.min(u.upLinkDbm(),down)-loss;
            var ev=new SatEval(s.id(),signal,detune,fArrive-rxHz,fArrive,u.downShiftHz(),u.look());
            if(best==null||ev.signalDbm()>best.signalDbm())best=ev;
        }
        return best;
    }

    static Sat byId(long id){for(Sat s:CATALOG)if(s.id==id)return s;return null;}

    private static boolean keepRxMode(RadioCatalog.Mode m,Sat s){return s.width()==0?m.fm():m==RadioCatalog.Mode.USB||m==RadioCatalog.Mode.LSB||m==RadioCatalog.Mode.CW;}
    private static boolean keepTxMode(RadioCatalog.Mode m,Sat s){return s.width()==0?m.fm():m==RadioCatalog.Mode.USB||m==RadioCatalog.Mode.LSB||m==RadioCatalog.Mode.CW;}

    /** Pure satellite VFO planner shared by handheld (personal panel tracking) and rotator-linked base radios. */
    static boolean applySatellitePlan(Tuning t,RadioCatalog.Model m,Sat s,double rateMps,boolean transmitting,boolean initialize){
        return applySatellitePlan(t,m,s,rateMps,transmitting,initialize,RadioCatalog.dual(m));
    }
    static boolean applySatellitePlan(Tuning t,RadioCatalog.Model m,Sat s,double rateMps,boolean transmitting,boolean initialize,boolean dualCapable){
        if(s==null)return false;
        boolean selAtEntry=t.bSelected;
        // Changing tracked satellite (or rotator target) must re-bind base RX/TX to the new satellite, never reuse old satellite's base.
        if(t.satFollowId!=0&&t.satFollowId!=s.id())initialize=true;
        t.satFollowId=s.id();
        boolean changed=false;
        int tone=s.tone!=0?2000+s.tone:0;
        if(initialize){
            t.satBaseRx=s.down();t.satBaseTx=s.up();
            RadioCatalog.Mode rxM=keepRxMode(t.mode,s)?t.mode:rxModeFor(s,m);
            RadioCatalog.Mode txM=keepTxMode(t.mode,s)?t.mode:txModeFor(s,m);
            if(dualCapable){
                t.bSelected=false;
                long rxWant=t.satDopplerAuto?rxTuneHz(s.down(),rateMps):s.down();
                long txWant=t.satDopplerAuto?txTuneHz(s.up(),rateMps):s.up();
                if(!m.allowed(txWant,txM))txWant=s.up();
                if(m.allowed(rxWant,rxM)){t.setSatelliteSplit(rxWant,rxM,txWant,txM,tone);changed=true;}
            }else{
                long initRx=t.satDopplerAuto?rxTuneHz(s.down(),rateMps):s.down();
                if(m.allowed(initRx,rxM)){t.hz=initRx;t.mode=rxM;t.offset=0;t.tone=tone;changed=true;}
            }
            t.satLastA=t.hz;t.satLastB=t.hasB()?t.second:0;
            return changed||selAtEntry!=t.bSelected;
        }
        if(!t.satDopplerAuto)return false;
        long downShift=Math.round(downlinkShiftHz(rateMps,s.down()));
        long txPre=Math.round(uplinkPrecompHz(rateMps,s.up()));
        // Absorb operator manual VFO trims since our last automatic write so CAT tracking and manual fine-tuning compose.
        if(!transmitting){
            if(t.satLastA>0&&t.hz!=t.satLastA)t.satBaseRx=t.hz-downShift;
            if(dualCapable&&t.satLastB>0&&t.second!=t.satLastB)t.satBaseTx=t.second-txPre;
        }
        long wantRx=Math.round(t.satBaseRx+downlinkShiftHz(rateMps,s.down()));
        long wantTx=Math.round(t.satBaseTx+uplinkPrecompHz(rateMps,s.up()));
        if(dualCapable){
            RadioCatalog.Mode rxM=keepRxMode(t.mode,s)?t.mode:rxModeFor(s,m);
            RadioCatalog.Mode curB=t.modeB()!=null?t.modeB():t.mode;
            RadioCatalog.Mode txM=keepTxMode(curB,s)?curB:txModeFor(s,m);
            if(!m.allowed(wantRx,rxM))return false;
            if(!m.allowed(wantTx,txM))txM=txModeFor(s,m);
            if(!m.allowed(wantTx,txM))wantTx=s.up();
            long oldA=t.hz,oldB=t.second;boolean oldSel=t.bSelected;RadioCatalog.Mode oldMode=t.mode;
            t.setSatelliteSplit(wantRx,rxM,wantTx,txM,tone);
            t.bSelected=transmitting;
            if(oldA!=t.hz||oldB!=t.second||oldSel!=t.bSelected||oldMode!=t.mode)changed=true;
        }else{
            RadioCatalog.Mode oldM=t.mode;long oldH=t.hz;int oldO=t.offset,oldT=t.tone;
            if(transmitting){RadioCatalog.Mode txM=keepTxMode(t.mode,s)?t.mode:txModeFor(s,m);if(m.allowed(wantTx,txM)){t.hz=wantTx;t.mode=txM;t.offset=0;t.tone=tone;}}
            else{RadioCatalog.Mode rxM=keepRxMode(t.mode,s)?t.mode:rxModeFor(s,m);if(m.allowed(wantRx,rxM)){t.hz=wantRx;t.mode=rxM;t.offset=0;t.tone=tone;}}
            if(oldM!=t.mode||oldH!=t.hz||oldO!=t.offset||oldT!=t.tone)changed=true;
        }
        t.satLastA=t.hz;t.satLastB=t.hasB()?t.second:0;
        return changed;
    }

    private static void saveHandheldTuning(ItemStack stack,GearItems.Handheld hm,Tuning t){
        GearItems.update(stack,tag->{net.minecraft.nbt.CompoundTag cfg=t.tag();for(String k:cfg.keySet())tag.put(k,cfg.get(k));});
        RadioDisplay.handheld(stack,hm.model.id(),t).apply(stack,GearItems.ant(stack));
    }

    /**
     * Restore receive VFO after satellite TX or when leaving satellite follow. Pure logic (offline-testable).
     * When applyDoppler=false, returns to the unshifted nominal/user base downlink (and nominal uplink on VFO B).
     */
    static boolean restoreDownlink(Tuning t,RadioCatalog.Model m,Sat s,double rateMps,boolean applyDoppler){
        if(t==null||t.satBaseRx<=0)return false;
        long downRef=s!=null?s.down():t.satBaseRx;
        long wantRx=t.satBaseRx+Math.round(applyDoppler?downlinkShiftHz(rateMps,downRef):0);
        boolean oldB=t.bSelected;long oldHz=t.hz,oldBHz=t.second;RadioCatalog.Mode oldMode=t.mode;
        t.bSelected=false;
        RadioCatalog.Mode rxM=s!=null?(keepRxMode(t.mode,s)?t.mode:rxModeFor(s,m)):(m.allowed(wantRx,t.mode)?t.mode:m.initial());
        if(!m.allowed(wantRx,rxM))rxM=m.allowed(t.satBaseRx,rxM)?rxM:(m.allowed(t.satBaseRx,m.initial())?m.initial():rxM);
        long finalRx=m.allowed(wantRx,rxM)?wantRx:t.satBaseRx;
        if(m.allowed(finalRx,rxM)){t.hz=finalRx;t.mode=rxM;}
        t.offset=0;
        if(dualCapablePlan(m,t)&&!applyDoppler&&t.satBaseTx>0&&m.allowed(t.satBaseTx,t.modeB()!=null?t.modeB():rxM)){
            t.second=t.satBaseTx;
        }
        t.satLastA=t.hz;t.satLastB=t.hasB()?t.second:0;
        return oldB!=t.bSelected||oldHz!=t.hz||oldBHz!=t.second||oldMode!=t.mode;
    }

    private static boolean dualCapablePlan(RadioCatalog.Model m,Tuning t){return RadioCatalog.dual(m)&&t.hasB();}

    /** Clears satellite auto-Doppler follow and restores unshifted receive downlink before dropping the base VFOs. */
    static void clearAutoFollow(Tuning t,RadioCatalog.Model m,Sat s){
        if(t.satBaseRx>0)restoreDownlink(t,m,s,0,false);
        t.bSelected=false;t.clearSatelliteFollow();
    }

    private static Sat deviceTrackingSatellite(Device device){
        if(device==null||!(device.getLevel() instanceof net.minecraft.server.level.ServerLevel sl))return null;
        for(Device ant:device.rfNeighborsThroughSwitch(sl)){
            if(ant!=null&&ant.rotator!=null&&ant.rotator.mode==RotatorControl.Mode.SATELLITE){Sat s=byId(ant.rotator.satellite);if(s!=null)return s;}
        }
        return null;
    }

    private static Sat trackingSatelliteFor(RadioServer.Endpoint e){
        if(e==null)return null;
        if(e.device()!=null)return deviceTrackingSatellite(e.device());
        return holding(e.player())?byId(selected.getOrDefault(e.player().getUUID(),0)):null;
    }

    /** Restore downlink on a block radio Tuning directly (used when the player has stepped out of session reach). */
    static boolean restoreDeviceDownlink(Device d,Tuning t){
        if(d==null||t==null||t.satBaseRx<=0)return false;
        Sat sat=deviceTrackingSatellite(d);
        long now=utc();
        Orbit.Look lk=sat!=null?look(sat.id(),now):null;
        double rate=lk!=null&&lk.el()>-5?rangeRateMps(sat.id(),now):0;
        return restoreDownlink(t,RadioCatalog.BY_ID.get(d.kind),sat,rate,t.satDopplerAuto);
    }

    /** Called when a TX session ends (release, timeout, disconnect, failure): restores downlink VFO unconditionally. */
    static boolean restoreTransmit(RadioServer.Endpoint e,Tuning t){
        if(t==null||t.satBaseRx<=0)return false;
        Sat sat=trackingSatelliteFor(e);
        long now=utc();
        Orbit.Look lk=sat!=null?look(sat.id(),now):null;
        double rate=lk!=null&&lk.el()>-5?rangeRateMps(sat.id(),now):0;
        return restoreDownlink(t,e.model(),sat,rate,t.satDopplerAuto);
    }

    static void disableAutoDoppler(RadioServer.Endpoint e){
        if(e==null)return;
        Sat sat=trackingSatelliteFor(e);
        clearAutoFollow(e.t(),e.model(),sat);
        e.save();
    }

    static void disableAutoDopplerHandheld(ServerPlayer p,GearItems.Handheld hm,ItemStack stack){
        Tuning ht=Tuning.read(GearItems.data(stack),hm.model);
        Sat sat=byId(selected.getOrDefault(p.getUUID(),0));
        clearAutoFollow(ht,hm.model,sat);
        saveHandheldTuning(stack,hm,ht);
    }

    static void satelliteAutoTuneCancel(ServerPlayer p){satelliteAutoTuneCancel(p,selected.getOrDefault(p.getUUID(),0));}

    static void satelliteAutoTuneCancel(ServerPlayer p,int satId){
        ItemStack stack=p.getMainHandItem();
        if(stack.getItem() instanceof GearItems.Handheld hm){
            Tuning t=Tuning.read(GearItems.data(stack),hm.model);
            if(t.satBaseRx!=0){clearAutoFollow(t,hm.model,byId(satId));saveHandheldTuning(stack,hm,t);}
        }
        var s=RadioServer.sessions.get(p.getUUID());
        if(s!=null){s.satCompOffsetHz=0;}
    }

    /** Immediate auto select + Doppler preset when the operator picks a satellite in the personal panel. */
    static void satelliteAutoTuneNow(ServerPlayer p,int id){
        Sat sat=byId(id);if(sat==null)return;
        var l=look(id,utc());if(l==null||l.el()<=0)return;
        ItemStack stack=p.getMainHandItem();
        if(stack.getItem() instanceof GearItems.Handheld hm){
            Tuning t=Tuning.read(GearItems.data(stack),hm.model);
            boolean changed=applySatellitePlan(t,hm.model,sat,rangeRateMps(id,utc()),false,true);
            if(changed)saveHandheldTuning(stack,hm,t);
        }
    }

    /** Forces one radio's VFOs onto the satellite currently followed by its linked rotator (used on rot_track click). */
    static void tuneRadioToRotatorSatellite(Device radio,int satId){
        Sat sat=byId(satId);if(sat==null||radio==null||radio.tuning==null||!radio.tuning.satDopplerAuto)return;
        Tuning t=radio.tuning;
        if(applySatellitePlan(t,RadioCatalog.BY_ID.get(radio.kind),sat,rangeRateMps(satId,utc()),false,t.satBaseRx==0))radio.setChanged();
    }

    /**
     * Called before starting PTT/CW so the radio transmits on the Doppler pre-compensated uplink from sample one.
     * Returns true only when a valid, in-coverage satellite uplink plan was actually applied; restores downlink on failure.
     */
    static boolean prepareTransmit(RadioServer.Endpoint e){
        if(e==null||!e.t().satDopplerAuto)return false;
        Sat sat=trackingSatelliteFor(e);
        if(sat==null)return false;
        long now=utc();
        Orbit.Look lk=look(sat.id(),now);
        if(lk==null||lk.el()<=0)return false;
        double rate=rangeRateMps(sat.id(),now);
        boolean hadBase=e.t().satBaseRx>0;
        if(e.t().satBaseTx==0)applySatellitePlan(e.t(),e.model(),sat,rate,true,true);
        applySatellitePlan(e.t(),e.model(),sat,rate,true,false);
        if(!sat.acceptsUplink(e.t().txHz())){
            if(hadBase)restoreDownlink(e.t(),e.model(),sat,rate,true);
            else e.t().clearSatelliteFollow();
            return false;
        }
        e.save();
        return true;
    }

    /** Server tick driver: personal-panel handhelds + base radios whose connected rotator is in SATELLITE mode. */
    static void tickAutoTune(net.minecraft.server.MinecraftServer server){
        long now=utc();
        for(ServerPlayer p:server.getPlayerList().getPlayers()){
            if(p.isSpectator()||!holding(p))continue;
            int id=selected.getOrDefault(p.getUUID(),0);if(id==0)continue;
            Sat sat=byId(id);if(sat==null)continue;
            var l=look(id,now);if(l==null||l.el()<=0)continue;
            ItemStack stack=p.getMainHandItem();
            if(!(stack.getItem() instanceof GearItems.Handheld hm))continue;
            Tuning t=Tuning.read(GearItems.data(stack),hm.model);
            if(!t.satDopplerAuto)continue;
            var sess=RadioServer.sessions.get(p.getUUID());
            boolean txing=sess!=null&&sess.satTxActive&&sess.txUntil>p.level().getGameTime();
            boolean changed=applySatellitePlan(t,hm.model,sat,rangeRateMps(id,now),txing,t.satBaseRx==0);
            if(changed)saveHandheldTuning(stack,hm,t);
        }
        Set<UUID> touched=new HashSet<>();
        for(var lvl:server.getAllLevels()){
            long gt=lvl.getGameTime();
            for(Device ant:Device.loaded(lvl)){
                if(ant.rotator==null||ant.rotator.mode!=RotatorControl.Mode.SATELLITE||!ant.enabled||ant.burnt||ant.isRemoved())continue;
                Sat sat=byId(ant.rotator.satellite);if(sat==null)continue;
                var l=look(sat.id(),now);if(l==null||l.el()<=0)continue;
                double rate=rangeRateMps(sat.id(),now);
                for(Device radio:ant.rfNeighborsThroughSwitch(lvl)){
                    if(radio==null||!radio.radio()||radio.tuning==null||radio.burnt||!radio.enabled||!radio.tuning.satDopplerAuto)continue;
                    if(!touched.add(radio.serial))continue;
                    boolean txing=false;
                    for(var s:RadioServer.sessions.values())if(s.origin==RadioServer.Origin.BLOCK&&s.pos!=null&&s.pos.equals(radio.getBlockPos())&&s.txUntil>gt){txing=true;break;}
                    Tuning t=radio.tuning;
                    if(applySatellitePlan(t,RadioCatalog.BY_ID.get(radio.kind),sat,rate,txing,t.satBaseRx==0)){
                        radio.setChanged();
                    }
                    long comp=txing&&t.satBaseTx>0?t.txHz()-t.satBaseTx:0;
                    for(var entry:RadioServer.sessions.entrySet()){
                        var s=entry.getValue();
                        if(s.origin==RadioServer.Origin.BLOCK&&s.pos!=null&&s.pos.equals(radio.getBlockPos())){
                            s.satCompOffsetHz=comp;
                            ServerPlayer sp=server.getPlayerList().getPlayer(entry.getKey());
                            if(sp!=null&&!s.background&&sp.level().getGameTime()%5==0)RadioServer.send(sp,s,"update");
                        }
                    }
                }
            }
        }
    }

}
