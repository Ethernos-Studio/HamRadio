package radio;

import java.util.*;
import net.minecraft.world.phys.Vec3;

/** Pure event calendar and trail samples in the simulation's metre-based local frame. */
public final class Meteors {
    public record Trail(long id,long starts,int flashTicks,int life,boolean shower,Vec3 upper,Vec3 lower,double intensity) {
        public double age(long clock){return clock-starts;}
        public boolean alive(long clock){return clock>=starts&&clock-starts<life;}
        public double radius(long clock){return 95+22*Math.sqrt(Math.max(0,age(clock)-flashTicks)*.05);}
        public double strength(long clock){
            if(!alive(clock))return 0;
            double t=age(clock)/life;
            return intensity*Math.pow(1-t,2)*Math.pow(95/radius(clock),2);
        }
        public Vec3 depositedEnd(long clock){return upper.lerp(lower,Math.clamp((age(clock)+1)/flashTicks,0,1));}
    }
    public static boolean shower(long day){long cycle=Math.floorDiv(day,13);return Math.floorMod(day,13)==4+Math.floorMod(mix(cycle),5);}
    public static boolean showerNight(long clock){long tick=Math.floorMod(clock,24000);return tick>=13000&&tick<23100&&shower(Math.floorDiv(clock,24000));}
    public static List<Trail> schedule(long seed,long day){
        boolean shower=shower(day);
        var r=new SplittableRandom(mix(seed+day*0x9e3779b97f4a7c15L));
        int number=shower?r.nextInt(18,27):r.nextInt(3,6);
        double radiant=r.nextDouble(Math.TAU);
        var events=new ArrayList<Trail>(number);
        for(int i=0;i<number;i++){
            long starts=day*24000+13_200+((i*9300L)+r.nextInt(7200))/number;
            double bearing=r.nextDouble(Math.TAU),range=Math.sqrt(r.nextDouble())*620_000;
            double x=Math.sin(bearing)*range,z=-Math.cos(bearing)*range;
            double az=shower?radiant+r.nextDouble(-.13,.13):r.nextDouble(Math.TAU);
            double y=r.nextDouble(90_000,102_000),drop=r.nextDouble(9_000,20_000),run=r.nextDouble(13_000,43_000);
            var end=new Vec3(x,y,z);
            var start=end.add(-Math.sin(az)*run,drop,Math.cos(az)*run);
            events.add(new Trail(mix(seed^starts^((long)i<<44)),starts,r.nextInt(9,21),r.nextInt(65,240),shower,start,end,r.nextDouble(.48,1.0)));
        }
        return List.copyOf(events);
    }
    private static long mix(long v){
        v=(v^(v>>>30))*0xbf58476d1ce4e5b9L;
        v=(v^(v>>>27))*0x94d049bb133111ebL;
        return v^(v>>>31);
    }
    private Meteors(){}
}
