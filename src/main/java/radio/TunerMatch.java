package radio;

/** Adapter facade for Groundwave's HamRadio-compatible antenna/tuner math. */
final class TunerMatch {
    static final double LIMIT=dev.groundwave.rf.TunerMatch.LIMIT;
    static Z impedance(String type,long tx,long resonant,double height,double wetness,double conductors){
        var z=dev.groundwave.rf.TunerMatch.impedance(type,tx,resonant,height,wetness,conductors);
        return new Z(z.r(),z.x());
    }
    static double gamma(Z z){return dev.groundwave.rf.TunerMatch.gamma(new dev.groundwave.rf.TunerMatch.Z(z.r,z.x));}
    static double swr(double gamma){return dev.groundwave.rf.TunerMatch.swr(gamma);}
    static double swr(String ant,long tx,long resonant){return dev.groundwave.rf.TunerMatch.swr(ant,tx,resonant);}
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
