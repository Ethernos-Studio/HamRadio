package radio;

/** Deterministic game atmosphere, advanced by the dimension's daylight clock. */
public final class SpaceWeather {
    static final long DAY = 24_000;
    public enum Region { D, E, F1, F2 }
    public record Layer(Region region,double height,double criticalMHz,double absorption,double width) {}
    public record Conditions(double sunlight, double height, double criticalMHz, double absorption, double extraNoise, String event, double sporadicE) {
        Conditions(double sunlight,double height,double criticalMHz,double absorption,double extraNoise,String event){
            this(sunlight,height,criticalMHz,absorption,extraNoise,event,0);
        }
        public Layer layer(Region region) {return switch(region){
            case D -> {var a=PropagationProfile.current.dLayer();yield new Layer(region,a[0],0,absorption,a[1]);}
            case E -> {var a=PropagationProfile.current.eLayer();yield new Layer(region,a[0],a[2]+a[3]*Math.sqrt(sunlight),0,a[1]);}
            case F1 -> {var a=PropagationProfile.current.f1Layer();yield new Layer(region,a[0]+a[1]*sunlight,sunlight>a[3]?criticalMHz*(a[4]+a[5]*sunlight):0,0,a[2]);}
            case F2 -> new Layer(region,height,criticalMHz,0,PropagationProfile.current.f2Layer()[2]);
        };}

        public double density(Region region,double incidence) {return switch(region){
            case D -> .7*incidence*Math.sqrt(sunlight)+.025*absorption*incidence;
            case E -> .05+.48*incidence*Math.sqrt(sunlight)+.65*sporadicE;
            case F1 -> .7*incidence*layer(region).criticalMHz()/4.6;
            case F2 -> (.27+.73*Math.sqrt(incidence))*criticalMHz/7.6;
        };}
    }

    public static Conditions at(long clock, double latitude) {
        return at(clock,clock,latitude);
    }

    static Conditions at(long clock, long localClock, double latitude) {
        long day = Math.floorDiv(clock, DAY);
        double tick = Math.floorMod(clock, DAY);
        double localTick=Math.floorMod(localClock,DAY);
        double solar = Math.sin(localTick * Math.TAU / DAY);
        double sunlight = Math.clamp(solar, 0, 1);
        double ionization = .5 + .5 * Math.sin((localTick - 1650) * Math.TAU / DAY);
        double heightened = pulse((Math.floorMod(day, 83) * DAY + tick), 11 * DAY, 8 * DAY);
        double flare = pulse((Math.floorMod(day, 9) * DAY + tick), 4 * DAY + 3750, 1000);
        double geomagnetic = pulse((Math.floorMod(day, 23) * DAY + tick), 12 * DAY + 8500, 28_000);
        double protons = pulse((Math.floorMod(day, 31) * DAY + tick), 21 * DAY, 20_000);
        double polar = Math.clamp((Math.abs(latitude)-55)/20,0,1);
        var f2=PropagationProfile.current.f2Layer();
        double height = f2[0] - f2[1] * ionization + 20_000 * heightened + 18_000 * geomagnetic;
        var feed = radio.propagation.LiveSpaceWeather.feed();
        long stamp = System.currentTimeMillis() / 1000;
        double liveSolar = feed.live(stamp) ? feed.solarFactor() : 1.0;
        double liveStorm = feed.live(stamp) ? feed.absorptionFactor() : 1.0;
        double critical = (f2[3] + f2[4] * ionization) * (1 + .32 * heightened) * (1 - .34 * geomagnetic) * liveSolar;
        double absorption = (1.5 + 7 * sunlight + 32 * flare * sunlight + 17 * protons * polar + 4.5 * geomagnetic) * liveStorm;
        double noise = 3 * flare * sunlight + 2.5 * geomagnetic;
        double sporadicE=pulse(Math.floorMod(day,7)*DAY+tick,2*DAY+4700,3400);
        var events = new java.util.ArrayList<String>();
        if (heightened > 0) events.add("太阳活动增强");
        if (flare > 0) events.add("太阳耀斑");
        if (geomagnetic > 0) events.add("地磁暴");
        if (protons > 0) events.add("太阳质子事件");
        if (sporadicE > 0) events.add("偶发 E 层增强");
        if (Ionosphere.disturbanceEnvelope(clock)>.03) events.add("行进电离层扰动");
        return new Conditions(sunlight,height,critical,absorption,noise,events.isEmpty()?"平静":String.join("、",events),sporadicE);
    }

    private static double pulse(double tick, double start, double duration) {
        double phase = (tick-start)/duration;
        return phase<=0||phase>=1?0:Math.sin(Math.PI*phase);
    }

    private record Sample(long clock,double latitude,Conditions conditions) {}
    private static final java.util.Map<net.minecraft.server.level.ServerLevel,Sample> SAMPLES=new java.util.WeakHashMap<>();

    static Conditions at(net.minecraft.server.level.ServerLevel level) {
        radio.propagation.LiveSpaceWeather.ensure();
        long clock=level.getDefaultClockTime();
        double latitude=SatelliteService.latitude();
        var cached=SAMPLES.get(level);
        if(cached!=null&&cached.clock==clock&&cached.latitude==latitude)return cached.conditions;
        var current=at(clock,latitude);
        SAMPLES.put(level,new Sample(clock,latitude,current));
        return current;
    }
}
