package radio;

/** Midpoint integration of collisional absorption through a spherical D-layer shell. */
final class SkyAbsorption {
    static final int MAX_SAMPLES=32;
    static int samplesPerSide(int hops){return switch(hops){case 1->4;case 2->3;case 3->2;default->throw new IllegalArgumentException("1–3 hops");};}
    @FunctionalInterface interface Column { Ionosphere.Column at(int sample,double ray); }
    static double integrate(double mhz,double elevation,int points,Column column){
        double omega=Math.TAU*mhz*1e6,earth=Ionosphere.EARTH_RADIUS;
        double sin=Math.sin(elevation),cos=Math.cos(elevation);
        double start=distance(sin,60_000),end=distance(sin,100_000);
        double ds=(end-start)/points,total=0;
        for(int j=0;j<points;j++){
            double ray=start+(j+.5)*ds;
            double h=Math.hypot(earth+ray*sin,ray*cos)-earth;
            var c=column.at(j,ray);
            double nu=2.0e6*Math.exp(-(h-75_000)/9200);
            double ne=c.bandElectrons(SpaceWeather.Region.D,h);
            // Weather adjusts the ionization estimate, not the ray or the deterministic sample coordinates.
            ne*=.82+.10*c.weather().absorption();
            total+=4.614e-5*ne*nu/(omega*omega+nu*nu)*ds;
        }
        return total;
    }
    static double shellLength(double elevation){
        double sin=Math.sin(elevation);
        return distance(sin,100_000)-distance(sin,60_000);
    }
    private static double distance(double sin,double height){
        double r=Ionosphere.EARTH_RADIUS;
        return Math.sqrt(r*r*sin*sin+2*r*height+height*height)-r*sin;
    }
    static double turning(double ratio){return 9*Math.pow(Math.clamp(ratio,0,1),3);}
    private SkyAbsorption(){}
}
