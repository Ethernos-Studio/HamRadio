package radio;

final class WeatherPhysics {
    private WeatherPhysics(){}
    static boolean integralProtection(String kind){return kind.equals("uv_antenna");}
    static boolean burns(double roll,boolean protectedByRod){return roll<(protectedByRod?.02:.50);}
    static boolean cascades(double roll){return roll<.30;}
    static boolean protects(double dx,double dy,double dz){return dy>=2&&dx*dx+dy*dy+dz*dz<=25;}
    static int bars(long amount,long capacity){return amount<=0?0:(int)Math.clamp((5*amount+capacity-1)/capacity,1,5);}
    static long wear(long old,long left,long capacity,int loss){return old>0&&left==0?Math.max(500,capacity-Math.clamp(loss,1,500)):capacity;}
    static double dust(double days){double x=Math.clamp(days/7,0,2);return Math.exp(-.5815754049028404*x-.11157177565710488*x*x);}
    static double fluctuation(long ticks,int seed){return 4.5*Math.sin(ticks/67.0+seed%1000)+2.5*Math.sin(ticks/211.0-seed%400);}
    static int dustLevel(long age){return (int)Math.clamp(Math.ceil((1-dust(age/24000.0))*5),0,4);}
    static boolean solarEvent(long tick){long day=Math.floorDiv(tick,24000);return Math.floorMod(day*day*31+day*7+11,83)<5&&Math.floorMod(tick,24000)<13000;}
    static double lightningNoise(long tick){long slot=tick/32;long x=(slot*0x9e3779b97f4a7c15L)^(slot>>>4);return (x>>>58)<11?20*Math.exp(-Math.floorMod(tick,32)/9.0):0;}
}
