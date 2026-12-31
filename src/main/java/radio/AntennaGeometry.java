package radio;

import java.util.*;

/** One block = one metre for physical antenna parts only. North-facing local coordinates. */
public final class AntennaGeometry {
    public static final Set<String> TYPES=types();
    private static Set<String> types(){var s=new LinkedHashSet<>(Set.of("yagi","gp","upright_v","inverted_v","horizontal_dipole","microwave_dish","uv_antenna","inverted_v_160","portable_hf",RotatorGeometry.KIND));s.addAll(YagiDesign.ALL);return Collections.unmodifiableSet(s);}
    static final double C=299_792_458.0;
    public static final double HEIGHT=3;
    public static final double UV_HEIGHT=4.7, PORTABLE_HF_HEIGHT=1.845;
    static boolean inverted(String kind){return kind.equals("inverted_v")||kind.equals("inverted_v_160");}
    public record Point(double x,double y,double z){
        Point blend(Point p,double t){return new Point(x+(p.x-x)*t,y+(p.y-y)*t,z+(p.z-z)*t);}
        public Point turn(int n){return switch(n&3){case 1->new Point(-z,y,x);case 2->new Point(-x,y,-z);case 3->new Point(z,y,-x);default->this;};}
    }
    public record Rod(Point a,Point b,double width,String material){}
    public record Cell(int x,int y,int z){}
    public static double halfWave(long hz){return .95*C/(2*Math.max(1_000_001L,hz));}
    public static double quarterWave(long hz){return .95*C/(4*Math.max(1_000_001L,hz));}
    public static double dishDiameter(long hz){return 8*C/Math.max(1_000_001L,hz);}
    private static Point p(double x,double y,double z){return new Point(x,y,z);}
    private static final Point TOP=p(0,3,0);
    public static double height(String kind,long hz){if(YagiDesign.isFixed(kind))return YagiDesign.pivotBase(kind);return RotatorGeometry.isRotatorFamily(kind)?RotatorGeometry.pivot(kind,hz,(RotatorGeometry.Aim)null):inverted(kind)?Math.max(3,Math.ceil(1+quarterWave(hz)*Math.sin(Math.PI/4))):kind.equals("portable_hf")?PORTABLE_HF_HEIGHT:3;}
    public static double highest(String kind,long hz){if(RotatorGeometry.isRotatorFamily(kind))return RotatorGeometry.pivot(kind,hz,(RotatorGeometry.Aim)null)+.52;if(kind.equals("uv_antenna"))return UV_HEIGHT;if(kind.equals("portable_hf"))return PORTABLE_HF_HEIGHT;if(kind.equals("microwave_dish"))return 3+dishDiameter(hz)/2;double h=height(kind,hz);for(Rod r:elements(kind,hz))h=Math.max(h,Math.max(r.a.y,r.b.y)+r.width/2);return h;}
    public static List<Rod> elements(String kind,long hz){
        if(YagiDesign.isKind(kind))return YagiDesign.isFixed(kind)?YagiDesign.elements(kind,hz):List.of();
        if(RotatorGeometry.isRotatorFamily(kind))return List.of();
        var r=new ArrayList<Rod>();hz=RadioCatalog.geometryFrequency(hz);double arm=quarterWave(hz);
        if(kind.equals("gp")){
            r.add(new Rod(TOP,p(0,3+arm,0),.036,"silver"));
            for(int i=0;i<4;i++)r.add(new Rod(TOP,p(arm*Math.cos(Math.PI/8),3-arm*Math.sin(Math.PI/8),0).turn(i),.034,"silver"));
        }else if(kind.equals("yagi")){
            double l=halfWave(hz), spacing=C/hz;boolean hf=hz<=30_000_000;
            double end=spacing*(hf?.19:.45);
            r.add(new Rod(p(0,3,spacing*.22),p(0,3,-end),.055,"alloy"));
            double[] marks=hf?new double[]{.20,0,-.17}:new double[]{.20,0,-.14,-.27,-.42};
            for(int i=0;i<marks.length;i++){
                double length=l*(i==0?1.05:i==1?1:.95-(i-2)*.035), z=spacing*marks[i];
                Point a=hf?p(-length/2,3,z):p(0,3-length/2,z),b=hf?p(length/2,3,z):p(0,3+length/2,z);
                r.add(new Rod(a,b,.035,"silver"));
            }
        }else if(!Set.of("microwave_dish","uv_antenna","portable_hf").contains(kind)){
            double angle=kind.equals("upright_v")?Math.PI/4:inverted(kind)?-Math.PI/4:0;
            double h=height(kind,hz);Point origin=p(0,h,0);
            for(int side:new int[]{-1,1}){
                Point end=p(side*arm*Math.cos(angle),h+arm*Math.sin(angle),0), collar=origin.blend(end,.97);
                r.add(new Rod(origin,collar,.028,inverted(kind)?"seal":"silver"));
                r.add(new Rod(collar,end,.046,kind.equals("upright_v")?"dark":"ceramic"));
            }
        }
        return r;
    }
    public static List<Rod> displayElements(String kind,long hz,boolean burnt){
        var source=elements(kind,hz);if(!burnt||kind.equals("inverted_v"))return source;
        if(YagiDesign.isKind(kind)&&source.size()>1){
            var out=new ArrayList<Rod>();Rod r=source.get(1);
            for(int i=0;i<source.size();i++){if(i!=1){out.add(source.get(i));continue;}
                double end=Math.min(.22/Math.max(.01,Math.hypot(Math.hypot(r.b.x-r.a.x,r.b.y-r.a.y),r.b.z-r.a.z)),.3);
                Point l=r.a.blend(r.b,.5-end),m=r.a.blend(r.b,.5+end);
                out.add(new Rod(r.a,l,r.width,r.material));out.add(new Rod(l,m,r.width,"charred"));out.add(new Rod(m,r.b,r.width,r.material));}
            return out;
        }
        var result=new ArrayList<Rod>();
        for(int i=0;i<source.size();i++){
            Rod r=source.get(i);double length=Math.hypot(Math.hypot(r.b.x-r.a.x,r.b.y-r.a.y),r.b.z-r.a.z);
            if(kind.equals("yagi")){
                if(i!=2){result.add(r);continue;}
                double end=Math.min(.22/length,.22);
                Point left=r.a.blend(r.b,.5-end),right=r.a.blend(r.b,.5+end);
                result.add(new Rod(r.a,left,r.width,r.material));result.add(new Rod(left,right,r.width,"charred"));result.add(new Rod(right,r.b,r.width,r.material));
            }else if(kind.equals("gp")||i%2==0){
                double end=Math.min((kind.equals("inverted_v_160")?.65:.22)/length,.25);Point join=r.a.blend(r.b,end);
                result.add(new Rod(r.a,join,r.width,"charred"));result.add(new Rod(join,r.b,r.width,r.material));
            }else result.add(r);
        }
        return result;
    }
    static void addCells(Set<Cell> out,Rod rod,int turn){
        Point a=rod.a.turn(turn),b=rod.b.turn(turn);double radius=rod.width/2;
        for(int x=(int)Math.floor(Math.min(a.x,b.x)+.5-radius);x<=(int)Math.floor(Math.max(a.x,b.x)+.5+radius);x++)
            for(int y=(int)Math.floor(Math.min(a.y,b.y)-radius);y<=(int)Math.floor(Math.max(a.y,b.y)+radius);y++)
                for(int z=(int)Math.floor(Math.min(a.z,b.z)+.5-radius);z<=(int)Math.floor(Math.max(a.z,b.z)+.5+radius);z++)
                    if(intersects(a,b,x-.5-radius,y-radius,z-.5-radius,x+.5+radius,y+1+radius,z+.5+radius))out.add(new Cell(x,y,z));
    }
    static boolean intersects(Point a,Point b,double x0,double y0,double z0,double x1,double y1,double z1){
        double lo=0,hi=1; double[] s={a.x,a.y,a.z},d={b.x-a.x,b.y-a.y,b.z-a.z},min={x0,y0,z0},max={x1,y1,z1};
        for(int i=0;i<3;i++){
            if(Math.abs(d[i])<1e-10){if(s[i]<min[i]||s[i]>max[i])return false;continue;}
            double t=(min[i]-s[i])/d[i],u=(max[i]-s[i])/d[i];lo=Math.max(lo,Math.min(t,u));hi=Math.min(hi,Math.max(t,u));if(lo>hi)return false;
        }return true;
    }
    static Cell blocked(Iterable<Cell> cells,java.util.function.Predicate<Cell> unavailable){
        for(Cell c:cells)if(unavailable.test(c))return c;return null;
    }
    public static Set<Cell> footprint(String kind,long hz,int turn){
        if(RotatorGeometry.isRotatorFamily(kind))return RotatorGeometry.cells(kind,hz,new RotatorGeometry.Aim(turn*90,0));
        return FixedAiming.clearance(kind,hz,new RotatorGeometry.Aim(turn*90,0));
    }
}
