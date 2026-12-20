package radio;

/** Offline geographic field. World X is east, Z is south; physical distances use the radio scale. */
public final class Ionosphere {
    public static final double EARTH_RADIUS = 6_371_000;
    private static final double PLASMA_COEFFICIENT = 8.98;
    public record Geo(double lat,double lon) {}
    public record Peak(double height,double width,double electrons) {}
    public record Column(SpaceWeather.Conditions weather,Peak d,Peak e,Peak f1,Peak f2,double disturbance) {
        public Peak peak(SpaceWeather.Region r){return switch(r){case D->d;case E->e;case F1->f1;case F2->f2;};}
        public double electrons(double altitude) {
            return density(d,altitude)+density(e,altitude)+density(f1,altitude)+density(f2,altitude);
        }
        public double bandElectrons(SpaceWeather.Region r,double altitude){return density(peak(r),altitude);}
        public double absorption(){return weather.absorption()*Math.clamp(d.electrons()/PropagationProfile.current.dLayer()[2],.04,1.7);}
        public double contrast(){return disturbance;}
    }
    public record Field(long clock,double latitude,double longitude,double scale) {
        public Geo at(double x,double z){
            return offset(new Geo(latitude,longitude),Math.atan2(x,-z),Math.hypot(x,z)*scale);
        }
        public double subsolarLongitude(){return wrap(longitude+(6000-Math.floorMod(clock,24000))*360.0/24000);}
        public Column at(Geo geo){
            double phase=Math.toRadians(wrap(geo.lon-longitude));
            long localClock=clock+Math.round(phase/Math.TAU*24000);
            var w=SpaceWeather.at(clock,localClock,geo.lat);
            double lat=Math.toRadians(geo.lat), lon=Math.toRadians(geo.lon);
            double quiet=.075*Math.sin(6*lat+3*lon)*Math.cos(7*lon-4*lat);
            double tid=disturbanceEnvelope(clock)*Math.sin(40*lat+38*lon-clock*Math.TAU/1750);
            double shift=tid*11000+5500*Math.cos(3*lat)*Math.cos(2*lon);
            double mod=1+.10*Math.cos(2*lat)*Math.sin(2*lon)+quiet+tid*.27;
            var d=w.layer(SpaceWeather.Region.D);
            // Near the terminator the D region decays sooner than the upper layers.
            double year=2*Math.PI*Math.floorMod(Math.floorDiv(clock,24_000),365)/365.0;
            double decl=.409*Math.sin(year-1.38),hour=(localClock-6000)*Math.TAU/24_000;
            double zenith=Math.sin(lat)*Math.sin(decl)+Math.cos(lat)*Math.cos(decl)*Math.cos(hour);
            double twilight=Math.clamp((zenith-.025)/.23,0,1);
            double daylight=twilight*twilight*(3-2*twilight);
            var dProfile=PropagationProfile.current.dLayer();
            double dne=(dProfile[3]+dProfile[4]*w.sunlight()*daylight)*dProfile[2]*(1+.028*w.absorption())*(1+quiet);
            var e=w.layer(SpaceWeather.Region.E);
            var f1=w.layer(SpaceWeather.Region.F1);
            var f2=w.layer(SpaceWeather.Region.F2);
            return new Column(w,new Peak(d.height(),d.width(),dne),peak(e,shift*.10,mod),peak(f1,shift*.45,mod),peak(f2,shift,mod),tid);
        }
        public Geo slice(double angle){
            // Sun direction is the left end of a meridional section; its top is north.
            double x=-Math.cos(angle), north=-Math.sin(angle);
            return new Geo(Math.toDegrees(Math.asin(Math.clamp(north,-1,1))),wrap(subsolarLongitude()+(x>=0?0:180)));
        }
    }
    public static Geo offset(Geo origin,double bearing,double metres){
        double a=Math.toRadians(origin.lat),d=metres/EARTH_RADIUS;
        double s=Math.sin(a)*Math.cos(d)+Math.cos(a)*Math.sin(d)*Math.cos(bearing);
        double lat=Math.asin(Math.clamp(s,-1,1));
        double lon=origin.lon+Math.toDegrees(Math.atan2(Math.sin(bearing)*Math.sin(d)*Math.cos(a),Math.cos(d)-Math.sin(a)*Math.sin(lat)));
        return new Geo(Math.toDegrees(lat),wrap(lon));
    }
    static double surfaceDistance(Geo a,Geo b){
        double dy=Math.toRadians(b.lat-a.lat)*.5, dx=Math.toRadians(wrap(b.lon-a.lon))*.5;
        double q=Math.pow(Math.sin(dy),2)+Math.cos(Math.toRadians(a.lat))*Math.cos(Math.toRadians(b.lat))*Math.pow(Math.sin(dx),2);
        return 2*EARTH_RADIUS*Math.asin(Math.sqrt(Math.clamp(q,0,1)));
    }
    public static double wrap(double degrees){return Math.IEEEremainder(degrees,360);}
    private static Peak peak(SpaceWeather.Layer layer,double shift,double factor){
        return new Peak(layer.height()+shift,layer.width(),Math.pow(layer.criticalMHz()*1e6/PLASMA_COEFFICIENT,2)*factor);
    }
    private static double density(Peak p,double altitude){
        double u=(altitude-p.height)/(p.width*.42);
        return Math.abs(u)>7?0:p.electrons*Math.exp(-.5*u*u);
    }
    static double frequency(double density){return PLASMA_COEFFICIENT*Math.sqrt(Math.max(0,density))/1e6;}
    static double disturbanceEnvelope(long clock){
        double phase=Math.floorMod(clock-6*24000L-8500,17*24000L)/4500.0;
        return phase>=1?0:Math.sin(Math.PI*phase);
    }
    public static double diagramRadius(double globeRadius,double altitude){
        return globeRadius*(1+Math.max(0,altitude)/305_000);
    }
    private Ionosphere(){}
}
