package radio;

import java.util.*;
import radio.AntennaGeometry.*;

public final class RotatorGeometry {
    public static final String KIND="rotator_yagi";
    public static final double MIN=-10, MAX=95, PAN=.6, TILT=.45, CRADLE_DROP=.36;
    public static boolean isRotatorFamily(String kind){return KIND.equals(kind)||YagiDesign.isRotator(kind);}

    public static List<Rod> elements(String kind,long hz){
        if(YagiDesign.isRotator(kind))return YagiDesign.elements(kind,hz);
        return elements(hz);
    }
    public static double pivot(String kind,long hz,Aim aim){
        if(YagiDesign.isRotator(kind)){
            double base=YagiDesign.pivotBase(kind);if(aim==null)return base;
            double below=0;for(var r:elements(kind,hz))below=Math.max(below,-Math.min(aim.transform(r.a()).y(),aim.transform(r.b()).y())+r.width()/2);
            // Continuous lift (no ceil): quantised pivot heights made the assembly jump 0.5-1 m while
            // tracking swept through those elevation angles, which read as "the array never rotates".
            return Math.max(base,below+1);
        }
        return aim==null?pivot(hz):pivot(hz,aim);
    }
    public static Set<Cell> cells(String kind,long hz,Aim aim){
        if(!YagiDesign.isRotator(kind))return cells(hz,aim);
        var result=new LinkedHashSet<Cell>();double y=pivot(kind,hz,aim);for(int i=0;i<=Math.floor(y+.18);i++)result.add(new Cell(0,i,0));
        for(var r:elements(kind,hz)){Point a=aim.transform(r.a()),b=aim.transform(r.b());thinCells(result,p(a.x(),a.y()+y,a.z()),p(b.x(),b.y()+y,b.z()),r.width()/2);}
        return result;
    }
    static Point feed(String kind,long hz){return YagiDesign.isRotator(kind)?YagiDesign.localFeed(kind,hz):feed(hz);}
    public static double highest(String kind,long hz,Aim aim){
        if(!YagiDesign.isRotator(kind))return highest(hz,aim);
        double y=pivot(kind,hz,aim),top=y;for(var r:elements(kind,hz)){var a=aim.transform(r.a());var b=aim.transform(r.b());top=Math.max(top,Math.max(a.y(),b.y())+y+r.width()/2);}return top;
    }
    public record Aim(double az,double el){
        public Point transform(Point p){double t=Math.toRadians(el),a=Math.toRadians(az);double y=p.y()*Math.cos(t)-p.z()*Math.sin(t),z=p.y()*Math.sin(t)+p.z()*Math.cos(t);return new Point(p.x()*Math.cos(a)-z*Math.sin(a),y,p.x()*Math.sin(a)+z*Math.cos(a));}
        public Point axis(){return transform(new Point(0,0,-1));}
        public Aim toward(Aim target){double d=Math.IEEEremainder(target.az-az,360);return new Aim(Math.abs(d)<=PAN?target.az:wrap(az+Math.copySign(PAN,d)),Math.abs(target.el-el)<=TILT?target.el:el+Math.copySign(TILT,target.el-el));}
    }
    public static double wrap(double a){return (a%360+360)%360;}
    public static Aim toward(double x,double y,double z,double fallback){double h=Math.hypot(x,z);return new Aim(h<1e-8?fallback:wrap(Math.toDegrees(Math.atan2(x,-z))),Math.toDegrees(Math.atan2(y,h)));}
    public static double pivot(long hz){return hf(hz)?Math.max(3.4,Math.ceil(.15*lambda(hz)+1)):3.75;}
    public static double pivot(long hz,Aim aim){
        double below=0;
        for(var r:elements(hz))below=Math.max(below,-Math.min(aim.transform(r.a()).y(),aim.transform(r.b()).y())+r.width()/2);
        return Math.max(pivot(hz),below+1);
    }
    static Point feed(long hz){return elements(hz).get(2).a().blend(elements(hz).get(2).b(),.5);}
    static boolean hf(long hz){return hz>0&&hz<=30_000_000;}
    static double lambda(long hz){return AntennaGeometry.C/Math.max(3_000_000,hz);}
    private static Point p(double x,double y,double z){return new Point(x,y,z);}
    private static void array(List<Rod> rods,long hz,double centre,boolean hf){
        double wave=lambda(hz), length=AntennaGeometry.halfWave(hz);
        for(int i=0;i<3;i++){
            double z=centre+wave*(i==0?.12:i==1?.025:-.12),a=length*(i==0?1.05:i==1?1:.93)/2;
            // V/U elements are vertical at zero tilt; HF elements are horizontal.
            rods.add(new Rod(hf?p(-a,0,z):p(0,-a,z),hf?p(a,0,z):p(0,a,z),hf?.038:.024,"silver"));
        }
    }
    public static List<Rod> elements(long hz){
        boolean hf=hf(hz);long f=hf?hz:145_500_000;double wave=lambda(f);var out=new ArrayList<Rod>();
        double rear=hf?.11:.128*wave,front=-(hf?.307:.15)*wave;
        double midpoint=(rear+front)/2;
        out.add(new Rod(p(0,0,rear-midpoint),p(0,0,front-midpoint),hf?.07:.044,"alloy"));
        array(out,f,(hf?-.157*wave:0)-midpoint,hf);
        if(hf){double z=-.132*wave-midpoint;out.add(new Rod(p(0,0,z-.09),p(0,0,z+.09),.14,"seal"));}
        if(!hf)array(out,435_000_000,-.13-midpoint,false);
        return out;
    }
    static double highest(long hz,Aim aim){
        double high=.13;for(var r:elements(hz))high=Math.max(high,Math.max(aim.transform(r.a()).y(),aim.transform(r.b()).y())+r.width()/2);
        return pivot(hz,aim)+high;
    }
    public static Set<Cell> cells(long hz,Aim aim){
        var result=new LinkedHashSet<Cell>();double y=pivot(hz,aim);for(int i=0;i<=Math.floor(y+.18);i++)result.add(new Cell(0,i,0));
        for(var r:elements(hz)){
            Point a=aim.transform(r.a()),b=aim.transform(r.b());
            thinCells(result,p(a.x(),a.y()+y,a.z()),p(b.x(),b.y()+y,b.z()),r.width()/2);
        }
        return result;
    }
    static void thinCells(Set<Cell> out,Point a,Point b,double r){
        // With samples at most half a block apart, each candidate hit lies in
        // the sample's own cell or one of its neighbours. The exact slab test
        // rejects the rest; never scan the cubic swept bounding box per tick.
        double dx=b.x()-a.x(),dy=b.y()-a.y(),dz=b.z()-a.z();
        int steps=Math.max(1,(int)Math.ceil(2*Math.hypot(Math.hypot(dx,dy),dz)));
        var visited=new HashSet<Cell>();int px=Integer.MIN_VALUE,py=px,pz=px;
        for(int i=0;i<=steps;i++){
            double f=i/(double)steps;int x=(int)Math.floor(a.x()+dx*f+.5),y=(int)Math.floor(a.y()+dy*f),z=(int)Math.floor(a.z()+dz*f+.5);
            if(x==px&&y==py&&z==pz)continue;px=x;py=y;pz=z;
            for(int u=x-1;u<=x+1;u++)for(int v=y-1;v<=y+1;v++)for(int w=z-1;w<=z+1;w++){
                var c=new Cell(u,v,w);
                if(visited.add(c)&&AntennaGeometry.intersects(a,b,u-.5-r,v-r,w-.5-r,u+.5+r,v+1+r,w+.5+r))out.add(c);
            }
        }
    }

}
