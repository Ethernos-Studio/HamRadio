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
    // Element pattern of a travelling-wave Yagi: reflector, driven element, then directors spaced 0.2 wavelength.
    private static final double[] YAGI3_POS={-.19,0,.19}, YAGI3_AMP={1.15,1,.92};
    private static final double[] YAGI5_POS={-.20,0,.20,.40,.60}, YAGI5_AMP={1.20,1,.94,.86,.78};
    private static double peak3, peak5;
    private static double peak(boolean portable){
        if(portable?peak3>0:peak5>0)return portable?peak3:peak5;
        double[] pos=portable?YAGI3_POS:YAGI5_POS, amp=portable?YAGI3_AMP:YAGI5_AMP;double best=0;
        for(double u=-1;u<=1.0001;u+=.002){double re=0,im=0;
            for(int i=0;i<pos.length;i++){double ph=Math.TAU*pos[i]*(u-1);re+=amp[i]*Math.cos(ph);im+=amp[i]*Math.sin(ph);}
            best=Math.max(best,Math.hypot(re,im));}
        if(best<=0)best=1;
        if(portable)peak3=best;else peak5=best;
        return best;
    }
    /** Peak-normalised array factor; keeps the old 6/10 dBi boresight gain so link budgets stay calibrated. */
    public static double yagi(double forwardCos,boolean portable) {
        double[] pos=portable?YAGI3_POS:YAGI5_POS, amp=portable?YAGI3_AMP:YAGI5_AMP;
        double re=0,im=0,u=Math.clamp(forwardCos,-1,1);
        for(int i=0;i<pos.length;i++){double ph=Math.TAU*pos[i]*(u-1);re+=amp[i]*Math.cos(ph);im+=amp[i]*Math.sin(ph);}
        double af=Math.hypot(re,im)/peak(portable);
        // Half-wave element in the boom plane: maximum along the boom, null along the element axis.
        double element=Math.cos(Math.PI/2*Math.sqrt(Math.max(0,1-u*u)))/Math.max(1e-4,Math.abs(u));
        double d=Math.max(1e-4,af*element), max=portable?6:10;
        return max+10*Math.log10(d*d);
    }
    /** Front-to-back ratio in dB, from the same array model. */
    public static double yagiFrontToBack(boolean portable){return yagi(1,portable)-yagi(-1,portable);}
    public static double wattsDbm(double watts) { return 30+10*Math.log10(watts); }
    public static double addDbm(double a,double b) { double h=Math.max(a,b),l=Math.min(a,b);return h+10*Math.log10(1+Math.pow(10,(l-h)/10)); }
    public static double skywave(double mhz,double m,boolean day){return skywave(mhz,m,day,0,64);}
    public static double skywave(double mhz,double m,boolean day,long tick,double altitude) {
        if(mhz>30 || m<65_000 || m>4_300_000) return 1e6;
        double layer=day?240_000:315_000, activity=WeatherPhysics.solarEvent(tick)?1.36:1.0;
        var feed=radio.propagation.LiveSpaceWeather.feed();long now=System.currentTimeMillis()/1000;
        double live=feed.live(now)?feed.solarFactor():1.0, storm=feed.live(now)?feed.absorptionFactor():1.0;
        double oblique=Math.hypot(m,2*layer)/(2*layer),muf=Math.min(40,(day?7.3:3.1)*oblique*activity*live),luf=(day?4.2:1.7)*Math.sqrt(oblique);
        if(mhz>muf*1.17)return 1e6;
        double absorb=(day?8:2.5)*oblique*Math.pow(Math.max(.5,luf/mhz),1.65)*storm;
        return freeSpace(mhz,Math.hypot(m,2*layer))+13+absorb+12*Math.pow(mhz/muf,3)+Math.abs(m/1_000_000-1.6)*4-Math.clamp((altitude-64)/200,0,3);
    }
}
