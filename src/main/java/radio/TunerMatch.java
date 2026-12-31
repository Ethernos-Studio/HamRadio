package radio;

/** Adapter facade for Groundwave's HamRadio-compatible antenna/tuner math, extended with upstream 3.3.6 models. */
final class TunerMatch {
    static final double LIMIT=dev.groundwave.rf.TunerMatch.LIMIT;
    static Z impedance(String type,long tx,long resonant,double height,double wetness,double conductors){
        return impedance(type,tx,resonant,height,wetness,conductors,22.5);
    }
    /** Reactance slope dX per unit (f/f0 - f0/f); different antenna families have very different Q. */
    static double reactanceSlope(String type){return switch(type){
        case "horizontal_dipole","inverted_v","inverted_v_160"->820;
        case "gp","uv_antenna"->1150;
        case "yagi","yagi_long","yagi_array_2x2","yagi_array_2x4","rotator_long","rotator_array_2x2","rotator_array_2x4"->640;
        case RotatorGeometry.KIND->560;
        case "portable_hf"->1250;
        default->900;};}
    static Z impedance(String type,long tx,long resonant,double height,double wetness,double conductors,double gpDroopDeg){
        double r=switch(type){case "gp"->36;case "yagi",RotatorGeometry.KIND->28;case "yagi_long","rotator_long","yagi_array_2x2","yagi_array_2x4","rotator_array_2x2","rotator_array_2x4"->50;case "horizontal_dipole"->73;case "upright_v"->58;case "portable_hf"->31;default->52;};
        double ratio=tx/(double)Math.max(1,resonant),h=Math.max(0,height)*tx/299792458.0;
        double ground=Math.exp(-2*h), wet=Math.clamp(wetness,0,1), near=Math.clamp(conductors,0,1);
        double droop=(type.equals("gp")||type.equals("uv_antenna"))?Math.clamp((gpDroopDeg-22.5)/22.5,-1,1):0;
        double rAdj=r*(1+.38*droop)*(1+ground*(.15+.12*wet))+9*near;
        double xAdj=reactanceSlope(type)*(ratio-1/ratio)+ground*(24*wet-11)+33*near-14*droop;
        return new Z(rAdj,xAdj);
    }
    /**
     * Radiation efficiency eta = Rr / (Rr + R_coil_loss) of a physically shortened antenna.
     * The ATU can cancel reactance to make SWR ~1, but the loading coil loss resistance still turns RF into heat.
     */
    public static double radiationEfficiency(String type,long tx,long resonant,double wetness){
        double physicalRatio;
        if(type.equals("portable_hf")){
            double fPhys=299792458.0/(4*AntennaGeometry.PORTABLE_HF_HEIGHT);
            physicalRatio=tx/(double)fPhys;
        }else physicalRatio=Math.min(1.0,tx/(double)Math.max(1,resonant));
        physicalRatio=Math.clamp(physicalRatio,.015,1.5);
        double rr=36*physicalRatio*physicalRatio;
        double xLoad=physicalRatio<.98?Math.min(6000,900*(1/physicalRatio-physicalRatio)):0;
        double q=Math.max(35,150*(1-.5*Math.clamp(wetness,0,1)));
        double rCoil=xLoad/q+1.2*(1-physicalRatio);
        return Math.clamp(rr/(rr+rCoil+1e-6),.01,.995);
    }
    /** Tuner insertion loss grows with impedance transformation ratio; lossless matching is not assumed. */
    public static double tunerLossDb(double swrBefore){
        if(!Double.isFinite(swrBefore)||swrBefore<=1.2)return .05;
        double s=Math.max(1.2,swrBefore);
        return Math.clamp(.06+.18*Math.log(s)*Math.sqrt(s/4.0),0,1.6);
    }
    static double gamma(Z z){return dev.groundwave.rf.TunerMatch.gamma(new dev.groundwave.rf.TunerMatch.Z(z.r,z.x));}
    static double swr(double gamma){return dev.groundwave.rf.TunerMatch.swr(gamma);}
    static double swr(String ant,long tx,long resonant){return resonant<=0||tx<=0?Double.POSITIVE_INFINITY:swr(gamma(impedance(ant,tx,resonant,1e6,0,0)));}
    static double feed(Z z,double db){return dev.groundwave.rf.TunerMatch.feed(new dev.groundwave.rf.TunerMatch.Z(z.r,z.x),db);}
    static Reflection vector(Z z,double db,long hz,long metres){
        var v=dev.groundwave.rf.TunerMatch.vector(new dev.groundwave.rf.TunerMatch.Z(z.r,z.x),db,hz,metres);
        return new Reflection(v.re(),v.im());
    }
    static Reading power(double watts,double gamma){
        var r=dev.groundwave.rf.TunerMatch.power(watts,gamma);
        return new Reading(r.forward(),r.reflected());
    }
    static double displayed(double g,double matchedAt){return dev.groundwave.rf.TunerMatch.displayed(g,matchedAt);}
    static boolean matched(long tx,long saved,double swr){return dev.groundwave.rf.TunerMatch.matched(tx,saved,swr);}
    public static double needle(double value,double target){return dev.groundwave.rf.TunerMatch.needle(value,target);}
    record Z(double r,double x){}
    record Reflection(double re,double im){
        double magnitude(){return Math.hypot(re,im);}
        Reflection referencedTo(Reflection match){
            // Delegate through the pure reflection math while keeping HamRadio's
            // historical record constructor/signatures.
            var ref=new dev.groundwave.rf.TunerMatch.Reflection(re,im).referencedTo(
                new dev.groundwave.rf.TunerMatch.Reflection(match.re,match.im));
            return new Reflection(ref.re(),ref.im());
        }
    }
    record Reading(double forward,double reflected){
        double swr(){return forward<=0?Double.NaN:TunerMatch.swr(Math.sqrt(reflected/forward));}
    }
    private TunerMatch(){}
}
