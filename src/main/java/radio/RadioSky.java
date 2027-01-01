package radio;

import java.util.*;
import net.minecraft.world.phys.Vec3;

/** Bounded, offline propagation candidates. Distances and heights inside the solver are in metres. */
final class RadioSky {
    private static final double R=Ionosphere.EARTH_RADIUS;
    private static final SpaceWeather.Region[] RETURN={SpaceWeather.Region.E,SpaceWeather.Region.F1,SpaceWeather.Region.F2};
    record Arc(SpaceWeather.Region region,double height,double elevation,double length,double excess) {}
    record Path(String kind,int hops,double loss,Vec3 tx,Vec3 rx,List<Vec3> points,long event,long expiry) {}
    record Hop(int number,double loss,double txEl,double rxEl,List<Vec3> peaks) {}
    interface Surface {
        /** Finite loss for a loaded, exposed reflection surface; otherwise infinity. */
        double reflect(Vec3 at);
        default double reflect(Vec3 at,double elevation,double mhz){return reflect(at);}
        double obstruction(Vec3 from,Vec3 to);
        default Vec3 bounce(Vec3 at){return at;}
    }
    record Landing(double distance,double height) {}
    static Landing landing(Ionosphere.Field f,double mhz,Vec3 from,Vec3 direction){
        if(mhz<=0||mhz>30||direction.y<0)return null;
        double el=Math.atan2(direction.y,Math.hypot(direction.x,direction.z));
        var axis=new Vec3(direction.x,0,direction.z).normalize();
        for(var region:RETURN){
            var col=f.at(f.at(from.x,from.z));
            double range=0;
            for(int i=0;i<3;i++){
                range=LinkMath.hopDistance(col.peak(region).height(),el);
                var middle=from.add(axis.scale(range/(2*f.scale())));
                col=f.at(f.at(middle.x,middle.z));
            }
            if(range<=4_300_000&&firstLayer(col,mhz,el)==region)return new Landing(range<10?0:range,col.peak(region).height());
        }
        return null;
    }
    static double horizonLoss(double range,double firstHeight,double secondHeight){
        return LinkMath.horizonLoss(range,firstHeight,secondHeight);
    }
    static List<Hop> hops(Ionosphere.Field f,double mhz,Vec3 a,Vec3 b,Surface surface){
        if(mhz<1||mhz>30)return List.of();
        double distance=Math.hypot(b.x-a.x,b.z-a.z)*f.scale();
        if(distance<15||distance>12_900_000)return List.of();
        var result=new ArrayList<Hop>(3);
        for(int n=1;n<=3;n++){
            double span=distance/n;
            if(span<15||span>4_300_000)continue;
            var legs=new ArrayList<List<Arc>>(n);
            var ground=new ArrayList<Vec3>(n+1);
            ground.add(a);
            double reflection=0;
            for(int i=1;i<n;i++){
                var bounce=surface.bounce(a.lerp(b,i/(double)n));
                double loss=surface.reflect(bounce);
                if(!Double.isFinite(loss)){reflection=loss;break;}
                ground.add(bounce);
            }
            if(!Double.isFinite(reflection))continue;
            ground.add(b);
            for(int i=0;i<n;i++){
                Vec3 p=ground.get(i),q=ground.get(i+1),mid=p.lerp(q,.5);
                var center=f.at(f.at(mid.x,mid.z));
                int samples=SkyAbsorption.samplesPerSide(n);
                var options=new ArrayList<Arc>(3);
                double referenceLoss=Double.NaN,referenceElevation=0;
                for(var region:RETURN){
                    var peak=center.peak(region);
                    var arc=arc(region,span,peak.height(),Ionosphere.frequency(center.bandElectrons(region,peak.height())),mhz);
                    if(arc==null||firstLayer(center,mhz,arc.elevation)!=region)continue;
                    if(!Double.isFinite(referenceLoss)){
                        referenceLoss=SkyAbsorption.integrate(mhz,arc.elevation,samples,(index,ray)->columnAlong(f,p,mid,arc,ray))
                                +SkyAbsorption.integrate(mhz,arc.elevation,samples,(index,ray)->columnAlong(f,q,mid,arc,ray));
                        referenceElevation=arc.elevation;
                    }
                    double d=referenceLoss*SkyAbsorption.shellLength(arc.elevation)/SkyAbsorption.shellLength(referenceElevation);
                    options.add(new Arc(region,arc.height,arc.elevation,arc.length,arc.excess+d));

                }
                if(options.isEmpty())break;
                legs.add(options);
            }
            if(legs.size()==n) combine(mhz,ground,legs,0,new ArrayList<>(),reflection,surface,result);
        }
        return List.copyOf(result);
    }
    private static void combine(double mhz,List<Vec3> ground,List<List<Arc>> legs,int i,List<Arc> arcs,
                                double reflection,Surface surface,List<Hop> output){
        if(i<legs.size()){
            for(var arc:legs.get(i)){arcs.add(arc);combine(mhz,ground,legs,i+1,arcs,reflection,surface,output);arcs.removeLast();}
            return;
        }
        double length=0,extra=reflection;
        var points=new ArrayList<Vec3>(arcs.size()*2-1);
        for(int j=0;j<arcs.size();j++){
            var a=ground.get(j);var b=ground.get(j+1);var arc=arcs.get(j);
            // Rise for diagnostics is capped; near-ground clearance is checked along the actual departure slope.
            double rise=Math.tan(arc.elevation)*Math.hypot(b.x-a.x,b.z-a.z)*.5;
            double obstruction=groundOcclusion(a,b,arc.elevation,surface)+groundOcclusion(b,a,arc.elevation,surface);
            if(obstruction>=25)return;
            var top=a.lerp(b,.5).add(0,Math.min(160,rise),0);
            if(j>0){
                double bounce=surface.reflect(a,(arcs.get(j-1).elevation+arc.elevation)*.5,mhz);
                if(!Double.isFinite(bounce))return;
                extra+=bounce;points.add(a);
            }
            points.add(top);
            length+=arc.length;extra+=arc.excess+obstruction;
        }
        output.add(new Hop(arcs.size(),RadioPhysics.freeSpace(mhz,length)+extra,arcs.getFirst().elevation,arcs.getLast().elevation,List.copyOf(points)));
    }
    private static double groundOcclusion(Vec3 a,Vec3 b,double elevation,Surface surface){
        Vec3 horizontal=new Vec3(b.x-a.x,0,b.z-a.z);
        double run=Math.min(96,horizontal.length()*.5);
        return surface.obstruction(a,a.add(horizontal.normalize().scale(run)).add(0,Math.min(768,run*Math.tan(elevation)),0));
    }
    private static Ionosphere.Column columnAlong(Ionosphere.Field f,Vec3 ground,Vec3 middle,Arc arc,double ray){
        double sin=Math.sin(arc.elevation),cos=Math.cos(arc.elevation);
        double end=arc.length*.5;
        double along=Math.atan2(ray*cos,R+ray*sin)/Math.atan2(end*cos,R+end*sin);
        var p=ground.lerp(middle,Math.clamp(along,0,1));
        return f.at(f.at(p.x,p.z));
    }
    private static Arc arc(SpaceWeather.Region r,double range,double height,double critical,double mhz){
        if(critical<=0)return null;
        double radius=R+height,angle=range/(2*R),up=radius*Math.cos(angle)-R,run=radius*Math.sin(angle);
        if(up<=0)return null;
        double half=Math.hypot(run,up),elevation=Math.atan2(up,run),muf=Math.min(38,critical*half/(radius-R*Math.cos(angle)));
        if(mhz>muf)return null;
        double extra=12+SkyAbsorption.turning(mhz/muf);
        return new Arc(r,height,elevation,2*half,extra);
    }
    private static SpaceWeather.Region firstLayer(Ionosphere.Column col,double mhz,double el){
        for(var region:RETURN){
            var p=col.peak(region);double radius=R+p.height();
            double muf=Ionosphere.frequency(col.bandElectrons(region,p.height()))*radius/Math.sqrt(radius*radius-Math.pow(R*Math.cos(el),2));
            if(mhz<=Math.min(38,muf)+1e-8)return region;
        }
        return null;
    }
    static Vec3 ray(Vec3 from,Vec3 toward,double elevation){
        Vec3 flat=new Vec3(toward.x-from.x,0,toward.z-from.z).normalize();
        return flat.scale(Math.cos(elevation)).add(0,Math.sin(elevation),0);
    }
    static Path scatter(Ionosphere.Field f,double mhz,Vec3 a,Vec3 b,Surface surface){
        if(mhz<15||mhz>54)return null;
        double distance=Math.hypot(b.x-a.x,b.z-a.z)*f.scale();
        if(distance<165_000||distance>2_300_000)return null;
        var center=a.lerp(b,.5);
        var diffuse=new Vec3(b.z-a.z,0,a.x-b.x).normalize();
        var weather=f.at(f.at(center.x,center.z)).weather();
        double phase=f.clock()*.002+center.x*f.scale()/270_000+center.z*f.scale()/180_000;
        double activity=Math.max(0,Math.sin(phase))*.50+weather.sporadicE()*.36+Ionosphere.disturbanceEnvelope(f.clock())*.34;
        if(activity<.32)return null;
        center=center.add(diffuse.scale(70_000/f.scale()*Math.sin(phase*.51)));
        var c=f.at(f.at(center.x,center.z));
        double altitude=c.e().height()+6500*Math.sin(phase*.83);
        double density=c.electrons(altitude);
        if(density<5e8)return null;
        double contrast=Math.abs(c.contrast())+.25*activity;
        double extra=27+18*Math.log10(mhz/20)-10*Math.log10(Math.max(.008,Math.min(1,density/1.2e11)*contrast));
        return scatteringPath("scatter",mhz,a,b,center,altitude,f.scale(),extra,surface,0,Long.MAX_VALUE);
    }
    /** VHF aurora-scatter path: active only during aurora events, 400-2400 blocks, heavy loss, mid reflection at 110 blocks. */
    static Path aurora(double mhz,Vec3 a,Vec3 b,double scale,Surface surface){
        if(!AuroraService.active()||mhz<144||mhz>148)return null;
        double dist=Math.hypot(b.x-a.x,b.z-a.z);
        if(dist<400||dist>2400)return null;
        var mid=a.lerp(b,.5);
        double h=110;
        double el=Math.atan2(h*2,dist);
        double loss=22+dist/120;
        return new Path("aurora",1,loss,RadioSky.ray(a,b,el),RadioSky.ray(b,a,el),List.of(mid.add(0,h,0)),0,Long.MAX_VALUE);
    }
    static Path meteor(double mhz,Vec3 a,Vec3 b,double scale,Meteors.Trail trail,long clock,Surface surface){
        double strength=trail.strength(clock);
        if(strength<.006||!(mhz>=50&&mhz<=54||mhz>=144&&mhz<=148))return null;
        double distance=Math.hypot(b.x-a.x,b.z-a.z)*scale;
        if(distance<120_000||distance>2_400_000)return null;
        Vec3 vector=trail.lower().subtract(trail.upper()).normalize();
        Vec3 end=trail.depositedEnd(clock);
        Path best=null;
        for(int i=0;i<5;i++){
            Vec3 spot=trail.upper().lerp(end,i*.25);
            var center=new Vec3(spot.x/scale,0,spot.z/scale);
            Vec3 first=toScatter(a,center,spot.y,scale),last=toScatter(b,center,spot.y,scale);
            if(first.y<=0||last.y<=0)continue;
            double specular=Math.abs(vector.dot(first.normalize().add(last.normalize()).normalize()));
            double skew=Math.abs(first.length()-last.length())/(first.length()+last.length());
            if(specular>.35||skew>.72)continue;
            double extra=13+18*Math.log10(mhz/50)-10*Math.log10(strength)+48*specular*specular+9*skew;
            var p=scatteringPath("meteor",mhz,a,b,center,spot.y,scale,extra,surface,trail.id(),expiry(trail,clock));
            if(p!=null&&(best==null||p.loss<best.loss))best=p;
        }
        return best;
    }
    private static long expiry(Meteors.Trail trail,long clock){
        long end=trail.starts()+trail.life();
        while(end>clock+1&&trail.strength(end-1)<.006)end--;
        return end;
    }
    static Vec3 toScatter(Vec3 station,Vec3 center,double altitude,double scale){
        double x=(center.x-station.x)*scale,z=(center.z-station.z)*scale;
        double d=Math.hypot(x,z),ang=d/R;
        double run=(R+altitude)*Math.sin(ang),rise=(R+altitude)*Math.cos(ang)-R-(station.y-64);
        return d<.01?new Vec3(0,rise,0):new Vec3(x*run/d,rise,z*run/d);
    }
    private static Path scatteringPath(String kind,double mhz,Vec3 a,Vec3 b,Vec3 center,double altitude,double scale,
                                       double extra,Surface surface,long id,long expiry){
        Vec3 first=toScatter(a,center,altitude,scale),last=toScatter(b,center,altitude,scale);
        if(first.y<=0||last.y<=0)return null;
        Vec3 tx=first.normalize(),rx=last.normalize();
        double angle=tx.dot(rx);
        if(angle>.72)return null;
        double blocked=surface.obstruction(a,a.add(tx.scale(80)))+surface.obstruction(b,b.add(rx.scale(80)));
        if(blocked>=25)return null;
        double loss=RadioPhysics.freeSpace(mhz,first.length()+last.length())+extra+blocked;
        var point=new Vec3(center.x,(a.y+b.y)/2+Math.min(160,altitude/(scale*30)),center.z);
        return new Path(kind,0,loss,tx,rx,List.of(point),id,expiry);
    }
    private RadioSky(){}
}
