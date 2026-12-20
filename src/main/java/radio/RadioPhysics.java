package radio;

public final class RadioPhysics {
    private RadioPhysics() {}
    public static long wireMeters(int x, int y, int z) {
        // World endpoints have bounded coordinates; integer correction avoids double rounding near exact lengths.
        long xx=(long)x*x, yy=(long)y*y, zz=(long)z*z;
        if(xx>Long.MAX_VALUE-yy || xx+yy>Long.MAX_VALUE-zz)return (long)Math.ceil(Math.hypot(Math.hypot(x,z),y));
        long sq=xx+yy+zz, root=(long)Math.sqrt(sq);
        if(root>3_037_000_499L||root*root>sq) --root;
        return root*root==sq?root:root+1;
    }
    public static boolean micInRange(double squaredDistance) { return squaredDistance <= 100; }
    public static double powerEfficiency(long length) { return Math.exp(-.0015 * Math.max(0,length)); }
    static long txEnergy(double watts,boolean portable){return portable?18+(long)Math.ceil(8*watts):165+(long)Math.ceil(5.5*watts);}
    public static final long BATTERY_CAPACITY=300_000, HAND_CAPACITY=30_000;
    public static long charge(long amount,long offered,long length,long capacity) {
        return Math.min(Math.max(0,capacity-amount),(long)Math.floor(offered*powerEfficiency(length)));
    }
    public static long draw(long delivered,long length) { return (long)Math.ceil(delivered/powerEfficiency(length)); }
    public static boolean daylight(long time) { return Math.floorMod(time,24_000)<12_000; }
    public static double freeSpace(double mhz,double meters) { return LinkMath.freeSpace(mhz,meters); }
    public static double coax(double mhz,long meters){return LinkMath.coax(mhz,meters);}
    static boolean radioPathReady(boolean powered,boolean clear,String ant,RadioCatalog.Band requested,String tuning){
        return powered&&clear&&requested!=null&&RadioCatalog.antennaTuned(ant,RadioCatalog.resonant(tuning),requested);
    }
    static double dishGain(double cosine){return 25.8+10*Math.log10(.000001+.999999*Math.exp(-Math.log(.999999/.499999)*Math.pow(Math.acos(Math.clamp(cosine,-1,1))/(Math.PI/8),2)));}
    public static double dipole(double axisCos) {
        return LinkMath.dipole(axisCos);
    }
    public static double yagi(double forwardCos,boolean portable) {
        double max=portable?6:10; return max+10*Math.log10(.004+.996*Math.pow(Math.max(0,forwardCos),4));
    }
    public static double wattsDbm(double watts) { return 30+10*Math.log10(watts); }
    public static double addDbm(double a,double b) { double h=Math.max(a,b),l=Math.min(a,b);return h+10*Math.log10(1+Math.pow(10,(l-h)/10)); }
    public static double skywave(double mhz,double m,boolean day){return skywave(mhz,m,day,0,64);}
    public static double skywave(double mhz,double m,boolean day,long tick,double altitude) {
        if(mhz>30 || m<65_000 || m>4_300_000) return 1e6;
        double layer=day?240_000:315_000, activity=WeatherPhysics.solarEvent(tick)?1.36:1.0;
        double oblique=Math.hypot(m,2*layer)/(2*layer),muf=Math.min(36,(day?7.3:3.1)*oblique*activity),luf=(day?4.2:1.7)*Math.sqrt(oblique);
        if(mhz>muf*1.17)return 1e6;
        double absorb=(day?8:2.5)*oblique*Math.pow(Math.max(.5,luf/mhz),1.65);
        return freeSpace(mhz,Math.hypot(m,2*layer))+13+absorb+12*Math.pow(mhz/muf,3)+Math.abs(m/1_000_000-1.6)*4-Math.clamp((altitude-64)/200,0,3);
    }
}
