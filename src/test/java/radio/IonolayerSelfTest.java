package radio;

import java.util.stream.LongStream;
import net.minecraft.world.phys.Vec3;

final class IonolayerSelfTest {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static final RadioSky.Surface SEA=new RadioSky.Surface(){
        public double reflect(Vec3 p){return 5;}
        public double obstruction(Vec3 a,Vec3 b){return 0;}
    };
    static void run(){
        var noon=new Ionosphere.Field(6000,40,120,25);
        var night=new Ionosphere.Field(18000,40,120,25);
        var here=noon.at(0,0);
        var col=noon.at(here);
        check(col.equals(noon.at(here)),"repeatable ionosphere column");
        check(col.electrons(110000)!=col.electrons(300000)&&col.electrons(110000)!=night.at(here).electrons(110000)
            &&col.electrons(300000)!=noon.at(new Ionosphere.Geo(10,120)).electrons(300000)
            &&col.electrons(110000)!=noon.at(new Ionosphere.Geo(40,-60)).electrons(110000),"density responds to latitude, longitude, altitude and local time");
        check(noon.at(noon.slice(Math.PI)).e().electrons()>noon.at(noon.slice(0)).e().electrons(),"sunward slice has a stronger E layer");
        check(Ionosphere.diagramRadius(40,310000)>80&&Ionosphere.diagramRadius(40,78000)<Ionosphere.diagramRadius(40,110000),"small Earth and amplified ordered layers");
        var a=new Vec3(0,72,0);var b=new Vec3(34_000,72,0);
        var hops=RadioSky.hops(noon,3.6,a,b,SEA);
        for(int n=1;n<=3;n++){
            int count=n;
            check(hops.stream().anyMatch(h->h.number()==count&&h.peaks().size()==2*count-1),"candidate with "+n+" hops");
        }
        var blocked=new RadioSky.Surface(){
            public double reflect(Vec3 p){return 5;}
            public double obstruction(Vec3 from,Vec3 to){return 26;}
        };
        var noBounce=new RadioSky.Surface(){
            public double reflect(Vec3 p){return Double.POSITIVE_INFINITY;}
            public double obstruction(Vec3 x,Vec3 y){return 0;}
        };
        check(RadioSky.hops(noon,3.6,a,b,blocked).isEmpty(),"blocked launch and landing reject sky paths");
        check(RadioSky.hops(noon,3.6,a,b,noBounce).stream().allMatch(h->h.number()==1),"unavailable bounce suppresses multi-hop only");
        check(RadioSky.hops(night,29,a,a.add(4000,0,0),SEA).isEmpty(),"above supported critical frequency");
        double one=hops.stream().filter(h->h.number()==1).mapToDouble(RadioSky.Hop::loss).min().orElseThrow();
        double three=hops.stream().filter(h->h.number()==3).mapToDouble(RadioSky.Hop::loss).min().orElseThrow();
        check(three>one+10&&RadioSky.horizonLoss(830000,5,5)>48&&RadioSky.horizonLoss(1000,5,5)==0,"extra reflections and beyond-horizon loss");
        check(LongStream.iterate(0,t->t+61).limit(500).anyMatch(t->RadioSky.scatter(new Ionosphere.Field(t,40,120,25),25,a,b,SEA)!=null)
            &&RadioSky.scatter(noon,145,a,b,SEA)==null,"temporary weak scatter and band gating");
        var trail=new Meteors.Trail(12,13000,15,170,true,new Vec3(425000,99000,-10000),new Vec3(425000,98000,10000),.95);
        var path=RadioSky.meteor(50.2,a,b,25,trail,13016,SEA);
        check(path!=null&&path.event()==trail.id()&&path.expiry()<trail.starts()+trail.life(),"shared meteor path and decay limit");
        var bad=new Meteors.Trail(14,13000,15,170,false,new Vec3(425000,104000,0),new Vec3(425000,90000,0),.95);
        check(RadioSky.meteor(50.2,a,b,25,bad,13016,SEA)==null&&RadioSky.meteor(50.2,a,b,25,trail,13170,SEA)==null
            &&RadioSky.meteor(430,a,b,25,trail,13016,SEA)==null&&RadioSky.meteor(50.2,a,b,25,trail,13016,blocked)==null,"no meteor return when misaligned, expired, blocked or out of band");
        check(trail.radius(13070)>trail.radius(13016)&&trail.strength(13070)<trail.strength(13016),"trail spreads and decays");
        for(long day=0;day<26;day++){
            var list=Meteors.schedule(345,day);int size=list.size();
            check(list.equals(Meteors.schedule(345,day))&&(Meteors.shower(day)?size>=18&&size<=26:size>=3&&size<=5),"deterministic nightly count and shower");
            check(list.stream().allMatch(t->Math.floorMod(t.starts(),24000)>=13000&&Math.floorMod(t.starts(),24000)<23100),"only nightly flashes");
        }
    }
    private IonolayerSelfTest(){}
}
