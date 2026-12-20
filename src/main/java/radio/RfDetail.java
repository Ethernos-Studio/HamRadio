package radio;

/** Small, deterministic corrections; no downloaded terrain maps or external weather dependency. */
final class RfDetail {
    private static final double C=299792458;
    enum Ground {
        SEA(80,.08), FRESH(75,.11), SOIL(14,.27), DRY(5,.38), BUILT(7,.50);
        final double epsilon,roughness;
        Ground(double epsilon,double roughness){this.epsilon=epsilon;this.roughness=roughness;}
        double conductivity(){return PropagationProfile.current.groundConductivity()[ordinal()];}
    }
    /** Horizontal and vertical Fresnel powers averaged for a mixed-polarization return. */
    static double bounce(Ground material,double mhz,double elevation){
        double s=Math.max(.015,Math.sin(elevation)),cos2=1-s*s;
        double k=material.epsilon-cos2,j=material.conductivity()/(Math.TAU*mhz*1e6*8.8541878128e-12);
        double root=Math.hypot(k,j),a=Math.sqrt((root+k)/2),b=-Math.sqrt(Math.max(0,(root-k)/2));
        double h=powerRatio(s,0,a,b),v=powerRatio(s*material.epsilon,-s*j,a,b);
        double wavelength=C/(mhz*1e6),r=4*Math.PI*material.roughness*s/wavelength;
        return Math.clamp(-10*Math.log10(Math.max(.0001,(h+v)*.5))+4.343*r*r+2,2,30);
    }
    private static double powerRatio(double x,double y,double a,double b){return ((x-a)*(x-a)+(y-b)*(y-b))/((x+a)*(x+a)+(y+b)*(y+b));}
    /** Conductivity correction for the previous empirical ground-wave model (not Sommerfeld integration). */
    static double groundCorrection(Ground ground,double mhz,double metres){
        if(ground==Ground.SEA||ground==Ground.SOIL)return 0;
        return Math.clamp(3.5*Math.log10(Ground.SOIL.conductivity()/ground.conductivity())*Math.log1p(metres/18_000)*Math.sqrt(Math.max(.15,mhz/7)),0,45);
    }
    static double groundImage(long hz,double height,double elevation,boolean vertical){
        if(hz>30_000_000||elevation<=0)return 0;
        double phase=4*Math.PI*hz*height*Math.sin(elevation)/C;
        double power=1+.46*.46+(vertical?1:-1)*.92*Math.cos(phase);
        return Math.clamp(10*Math.log10(power),-5,3.3);
    }
    static double twoRayDb(double relativeDb,long gameTime,double phaseOffset){
        if(relativeDb<-24||relativeDb>0)return 0;
        double a=Math.pow(10,relativeDb/20);
        return 10*Math.log10(Math.max(.055,1+a*a+2*a*Math.cos(gameTime*.134+phaseOffset)));
    }
    static double rainLoss(double mhz,double metres,boolean thunder){return rainLoss(mhz,metres,thunder,0,false);}
    static double rainLoss(double mhz,double metres,boolean thunder,double elevation,boolean vertical){
        return RainAttenuation.specific(mhz/1000,thunder?28:6,elevation,vertical?Math.PI/2:0)*Math.min(10,metres/1000);
    }
    static double yagiElevation(long hz,double height){
        double h=height*hz/C;
        return Math.asin(Math.min(1,1/(4*Math.max(.25,h))));
    }
    static double coupling(long hz,double separation){
        double half=C/(2*hz);
        return separation<half?3-2*Math.max(0,separation)/half:0;
    }
    private RfDetail(){}
}
