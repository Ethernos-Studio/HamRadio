package radio;

import radio.orbit.Orbit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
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
    static void stop(){if(worker!=null){worker.shutdownNow();worker=null;}selected.clear();browsing.clear();listening.clear();lastRequest.clear();orbits.clear();passes.clear();passEpoch.clear();refreshing=false;}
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
        else if(c.op().equals("sat_cancel")){selected.remove(id);sendTrack(p,null);}
        else if(c.op().equals("sat_browse")||c.op().equals("sat_select")){
            int n;try{n=Integer.parseInt(c.arg());}catch(NumberFormatException e){return true;}
            if(CATALOG.stream().noneMatch(s->s.id==n))return true;browsing.put(id,n);
            if(c.op().equals("sat_select")){Orbit.Look l=look(n,utc());if(!holding(p))AntennaPlacement.red(p,"副手持个人面板、主手持手台后可选中卫星。");else if(l==null||l.el()<=0)AntennaPlacement.red(p,l==null?"公开轨道数据缺失或已过期。":"卫星在地平线以下，不能追踪。");else{selected.put(id,n);sendTrack(p,l);}}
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
        m.put("catalog",CATALOG);m.put("view",n);m.put("selected",selected.getOrDefault(id,0));m.put("now",now);m.put("look",l);m.put("epoch",o==null?0:o.epoch());m.put("sample",samplePoint);m.put("lat",point.lat());m.put("lon",point.lon());m.put("passes",l==null?List.of():passes.getOrDefault(n,List.of()).stream().filter(x->x.set()>now).toList());
        ServerPlayNetworking.send(p,new Packets.State(op,RadioServer.JSON.toJson(m)));
    }
    static int trackingKey(RadioServer.Endpoint e,RadioServer.Site site){
        if(site.rotator()!=null){var r=site.rotator();return r.mode==RotatorControl.Mode.SATELLITE?r.satellite:0;}
        return holding(e.player())?selected.getOrDefault(e.player().getUUID(),0):0;
    }
    static long audioCarrier(RadioServer.Endpoint tx,RadioServer.Site src){
        int key=trackingKey(tx,src);
        for(var sat:CATALOG)if(sat.id==key)return sat.translated(tx.t().txHz());
        return tx.t().txHz();
    }
    static double audioDoppler(RadioServer.Endpoint tx,RadioServer.Site src,RadioServer.Site dst,long hz){
        int key=trackingKey(tx,src);long now=utc();
        var a=look(key,now-1);var b=look(key,now+1);
        if(a==null||b==null)return 0;
        // Correct the common observer range by the receiving antenna's projected baseline.
        var eastNorth=new net.minecraft.world.phys.Vec3(dst.pos().x,0,dst.pos().z).scale(RadioCatalog.distanceScale);
        double rangeRate=(b.range()-a.range())*500-.5*direction(b).subtract(direction(a)).dot(eastNorth);
        return Math.clamp(-rangeRate*hz/299792458.,-650,650);
    }
    static double satelliteSignal(RadioServer.Endpoint tx,RadioServer.Endpoint rx){
        return satelliteSignal(tx,rx,rx.t().rxHz(),rx.t().rxMode());
    }
    /** One watched channel: the satellite downlink is evaluated on that frequency and mode. */
    static double satelliteSignal(RadioServer.Endpoint tx,RadioServer.Endpoint rx,long rxHz,RadioCatalog.Mode rxMode){
        var src=tx.site(tx.t().txHz(),true);var dst=rx.site(rxHz);
        if(src==null||dst==null)return -250;
        int key=trackingKey(tx,src);if(key==0||key!=trackingKey(rx,dst))return -250;
        long now=utc();Sat sat=CATALOG.stream().filter(s->s.id==key).findFirst().orElse(null);var l=look(key,now);
        if(l==null||!RotatorControl.above(l.el())||sat==null||!sat.supportsTx(tx.t().currentMode())||!sat.supportsRx(tx.t().currentMode(),rxMode)||!sat.acceptsUplink(tx.t().txHz())||Math.abs(rxHz-sat.translated(tx.t().txHz()))>(sat.width==0?1000:200)||sat.tone!=0&&tx.t().currentTone()!=2000+sat.tone)return -250;
        Orbit o=orbits.get(key);if(sat.sunlightOnly&&(o==null||!o.sunlight(now)))return -250;
        String a=src.ant(),b=dst.ant();
        if(tx.device()==null&&!a.equals("portable_yagi")||rx.device()==null&&!b.equals("rubber_duck")&&!b.equals("portable_yagi"))return -250;
        if(tx.device()!=null&&!"yagi".equals(a)&&src.rotator()==null||rx.device()!=null&&!"yagi".equals(b)&&dst.rotator()==null)return -250;
        var to=direction(l);
        double gainA=src.rotator()==null?RadioPhysics.yagi(src.direction().dot(to),true):src.gain(to)-RadioPhysics.coax(tx.t().txHz()/1e6,src.coax());
        double gainB=b.equals("rubber_duck")?-8:dst.rotator()==null?RadioPhysics.yagi(dst.direction().dot(to),true):dst.gain(to)-RadioPhysics.coax(rxHz/1e6,dst.coax());
        double up=RadioPhysics.wattsDbm(tx.watts())+gainA+4-RadioPhysics.freeSpace(sat.up/1e6,l.range()*1000)+27;
        double down=36+gainB-RadioPhysics.freeSpace(sat.down/1e6,l.range()*1000)+27;
        return Math.min(up,down);
    }
}
