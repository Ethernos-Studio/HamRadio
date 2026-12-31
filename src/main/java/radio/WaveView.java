package radio;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Short-lived propagation diagnostics scoped to players using the item in this dimension. */
final class WaveView {
    private record Observer(ServerLevel level) {}
    private record Point(double x,double y,double z) {
        Point(Vec3 p){this(p.x,p.y,p.z);}
    }
    private record Trace(Point start, Point end, Point bend, String kind, long hz,List<Point> turns,long event,long expiry) {
        Trace(Point a,Point b,Point pivot,String kind,long hz){this(a,b,pivot,kind,hz,pivot==null?List.of():List.of(pivot),0,Long.MAX_VALUE);}
    }
    record Prediction(Vec3 axis, double groundDistance, double virtualHeight) {}
    private record RayKey(String kind,long hz,long ax,long ay,long az,long bx,long by,long bz) {}
    private record Entry(Trace trace,long until) {}
    private static final Map<UUID, Observer> observers = new HashMap<>();
    private static final Map<UUID,Long> lastToggle = new HashMap<>();
    private static final Map<ServerLevel, LinkedHashMap<RayKey,Entry>> traces = new WeakHashMap<>();

    static void toggle(ServerPlayer player) {
        if(player.isSpectator()||!ServerPlayNetworking.canSend(player,Packets.State.TYPE))return;
        long now=player.level().getGameTime();
        UUID id=player.getUUID();
        if(now-lastToggle.getOrDefault(id,-20L)<7)return;
        lastToggle.put(id,now);
        if(observers.remove(id)!=null)send(player,"wave_off",Map.of());
        else {
            observers.put(id,new Observer(player.level()));
            send(player,"wave_on",Map.of());
        }
    }

    static void tick(ServerPlayer player) {
        UUID id=player.getUUID();
        Observer observer=observers.get(id);
        if(observer==null)return;
        ServerLevel level=player.level();
        if(observer.level!=level||!player.isAlive()||player.isSpectator()||!holdsGlasses(player)){
            observers.remove(id);
            send(player,"wave_off",Map.of());
            return;
        }
        long now=level.getGameTime();
        if((now+player.getId())%5!=0)return;
        Vec3 eye=player.getEyePosition();
        var entries=traces.getOrDefault(level,new LinkedHashMap<>());
        long clock=level.getDefaultClockTime();
        entries.values().removeIf(entry->entry.until<=now||entry.trace.expiry<=clock);
        var result=new ArrayList<Trace>();
        for(var entry:entries.reversed().values()){
            Trace trace=entry.trace;
            if(result.size()>=32)break;
            Point last=trace.start;boolean visible=false;
            for(var turn:trace.turns){visible|=near(eye,last,turn);last=turn;}
            if(visible||near(eye,last,trace.end))result.add(trace);
        }
        send(player,"waves",result);
    }

    private static boolean near(Vec3 eye, Point a, Point b) {
        Vec3 start=new Vec3(a.x,a.y,a.z), end=new Vec3(b.x,b.y,b.z);
        return WaveRange.clip(start,end,eye)!=null;
    }

    private static boolean holdsGlasses(ServerPlayer player){
        var glasses=HamRadio.ITEMS.get("3k_glasses");
        return player.getMainHandItem().is(glasses)||player.getOffhandItem().is(glasses);
    }
    private static void send(ServerPlayer player,String op,Object data){
        if(ServerPlayNetworking.canSend(player,Packets.State.TYPE))ServerPlayNetworking.send(player,new Packets.State(op,RadioServer.JSON.toJson(data)));
    }

    static void tracePath(ServerLevel level,Vec3 a,Vec3 b,String kind,List<Vec3> turns,long hz,long event,long expiry){
        if(observers.values().stream().noneMatch(observer->observer.level==level))return;
        var map=traces.computeIfAbsent(level,key->new LinkedHashMap<>());
        var key=new RayKey(kind,hz,Math.round(a.x/2),Math.round(a.y/2),Math.round(a.z/2),Math.round(b.x/2),Math.round(b.y/2),Math.round(b.z/2));
        var middle=turns.stream().map(Point::new).toList();
        map.putLast(key,new Entry(new Trace(new Point(a),new Point(b),null,kind,hz,middle,event,expiry),level.getGameTime()+(expiry==Long.MAX_VALUE?42:6)));
        if(map.size()>160)map.pollFirstEntry();
    }
    private static void primary(ServerLevel level, String emitter, int ray, Vec3 start, Vec3 axis, long hz) {
        Vec3 end=start.add(axis.normalize().scale(WaveRange.BLOCKS));
        var map=traces.computeIfAbsent(level,key->new LinkedHashMap<>());
        var key=new RayKey("beam/"+emitter,ray,0,0,0,0,0,0);
        map.putLast(key,new Entry(new Trace(new Point(start),new Point(end),null,"beam",hz),level.getGameTime()+12));
        if(map.size()>160)map.pollFirstEntry();
    }

    static void emission(RadioServer.Endpoint tx,RadioServer.Site src){
        var level=tx.level();
        if(observers.values().stream().noneMatch(observer->observer.level==level))return;
        Vec3 origin=src.pos();
        long hz=tx.t().txHz();
        String emitter=emitter(tx);
        var axes=emissionAxes(src);
        for(int i=0;i<axes.size();i++)primary(level,emitter,i,origin,axes.get(i),hz);
        // Remove arms left over after switching from an omnidirectional antenna to a directional one.
        var map=traces.get(level);
        if(map!=null)for(int i=axes.size();i<8;i++)map.remove(new RayKey("beam/"+emitter,i,0,0,0,0,0,0));
    }

    private static String emitter(RadioServer.Endpoint tx){
        return (tx.device()==null?tx.player().getUUID():tx.device().serial).toString();
    }

    static Prediction prediction(RadioServer.Site src, SpaceWeather.Conditions weather){
        Vec3 axis=src.direction().normalize();
        double elevation=Math.toDegrees(Math.atan2(axis.y,Math.hypot(axis.x,axis.z)));
        if(elevation<0||elevation>90)return null;
        var path=RotatorPropagation.firstReturn(src.hz()/1_000_000.0,elevation,weather);
        return new Prediction(axis,path==null?-1:path.distance(),path==null?0:path.height());
    }

    static void finishEmission(RadioServer.Endpoint tx,RadioServer.Site src,boolean matched){
        var level=tx.level();
        if(observers.values().stream().noneMatch(observer->observer.level==level))return;
        var map=traces.get(level);
        var key=new RayKey("prediction/"+emitter(tx),0,0,0,0,0,0,0);
        map.remove(key);
        if(matched||src.forceGround()||!RadioCatalog.hf(src.hz()))return;
        var field=RadioServer.ionosphere(level);
        Vec3 actual=src.skyAxis().normalize();
        if(actual.y<0)return;
        var landing=RadioSky.landing(field,src.hz()/1e6,src.pos(),actual);
        var prediction=new Prediction(actual,landing==null?-1:landing.distance(),landing==null?0:landing.height());
        Vec3 origin=src.pos(),axis=prediction.axis();
        var axes=emissionAxes(src);
        boolean sharesPrimary=axes.size()==1&&sameRay(axes.getFirst(),axis);
        String kind="sky_preview";
        Vec3 start=origin,bend=null,end;
        if(prediction.groundDistance()<0){
            kind="escape";
            end=origin.add(axis.scale(WaveRange.BLOCKS));
            if(sharesPrimary)key=new RayKey("beam/"+emitter(tx),0,0,0,0,0,0,0);
        }else{
            // Scale both axes together so the preview departs at the actual launch angle.
            var horizontal=new Vec3(axis.x,0,axis.z).normalize();
            double half=prediction.groundDistance()/2;
            // Derive the tangent-plane leg from the same spherical layer used by landing().
            double angle=half/RotatorPropagation.R,radius=RotatorPropagation.R+prediction.virtualHeight();
            double rise=radius*Math.cos(angle)-RotatorPropagation.R;
            double run=radius*Math.sin(angle);
            double visualScale=Math.min(1/(100*RadioCatalog.distanceScale),WaveRange.BLOCKS/Math.max(1,Math.hypot(run,rise)));
            bend=origin.add(horizontal.scale(run*visualScale)).add(0,rise*visualScale,0);
            end=origin.add(horizontal.scale(2*run*visualScale));
            // At zenith the return retraces the launch. One segment is sufficient.
            if(run<.001){
                end=bend;bend=null;
                if(sharesPrimary)return;
            }else if(sharesPrimary){
                start=bend;bend=null;
            }
        }
        map.putLast(key,new Entry(new Trace(new Point(start),new Point(end),bend==null?null:new Point(bend),kind,src.hz()),level.getGameTime()+12));
        if(map.size()>160)map.pollFirstEntry();
    }

    static boolean sameRay(Vec3 first,Vec3 second){
        return first.normalize().dot(second.normalize())>.99999;
    }

    static List<Vec3> emissionAxes(RadioServer.Site src){
        if(src.rotator()!=null||YagiDesign.isKind(src.ant())||Set.of(RotatorGeometry.KIND,"portable_yagi","yagi","microwave_dish").contains(src.ant()))return List.of(src.direction());
        if(Set.of("upright_v","inverted_v","inverted_v_160","horizontal_dipole").contains(src.ant()))return List.of(src.direction(),src.direction().scale(-1));
        var axes=new ArrayList<Vec3>(8);
        for(int i=0;i<8;i++){
            double angle=i*Math.TAU/8;
            var axis=new AntennaGeometry.Point(Math.cos(angle),0,Math.sin(angle));
            if(src.fixedAim()!=null)axis=src.fixedAim().transform(axis);
            axes.add(new Vec3(axis.x(),axis.y(),axis.z()));
        }
        return axes;
    }

    static void disconnect(UUID player){observers.remove(player);lastToggle.remove(player);}
    static void clear(){observers.clear();lastToggle.clear();traces.clear();}
    private WaveView(){}
}
