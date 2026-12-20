package radio;

/** The reflection calculation is physical; the antenna impedance inputs are estimated. */
final class TunerMatch {
    static final double LIMIT=5;
    record Z(double r,double x){}
    static Z impedance(String type,long tx,long resonant,double height,double wetness,double conductors){
        double r=switch(type){case "gp"->36;case "yagi",RotatorGeometry.KIND->28;case "horizontal_dipole"->73;case "upright_v"->58;case "portable_hf"->31;default->52;};
        double ratio=tx/(double)Math.max(1,resonant),h=Math.max(0,height)*tx/299792458.0;
        double ground=Math.exp(-2*h), wet=Math.clamp(wetness,0,1), near=Math.clamp(conductors,0,1);
        return new Z(r*(1+ground*(.15+.12*wet)) + 9*near, 900*(ratio-1/ratio)+ground*(24*wet-11)+33*near);
    }
    static double gamma(Z z){return Math.hypot(z.r-50,z.x)/Math.hypot(z.r+50,z.x);}
    static double swr(double gamma){return gamma>=1?Double.POSITIVE_INFINITY:(1+gamma)/(1-gamma);}
    static double swr(String ant,long tx,long resonant){return resonant<=0||tx<=0?Double.POSITIVE_INFINITY:swr(gamma(impedance(ant,tx,resonant,1e6,0,0)));}
    static double feed(Z z,double db){return gamma(z)*Math.pow(10,-Math.max(0,db)/10);}
    record Reflection(double re,double im){
        double magnitude(){return Math.hypot(re,im);}
        Reflection referencedTo(Reflection match){
            // Ideal lossless matching network: transform current vector about the saved match.
            double ar=1-match.re*re-match.im*im, ai=match.im*re-match.re*im;
            double den=ar*ar+ai*ai,br=re-match.re,bi=im-match.im;
            return den<=1e-12?new Reflection(1,0):new Reflection((br*ar+bi*ai)/den,(bi*ar-br*ai)/den);
        }
    }
    static Reflection vector(Z z,double db,long hz,long metres){
        double a=z.r+50,b=z.x,k=a*a+b*b;
        double re=((z.r-50)*a+b*b)/k,im=100*b/k;
        double phase=Math.IEEEremainder(-4*Math.PI*hz*metres/(.83*299792458),2*Math.PI),loss=Math.pow(10,-Math.max(0,db)/10);
        return new Reflection(loss*(re*Math.cos(phase)-im*Math.sin(phase)),loss*(im*Math.cos(phase)+re*Math.sin(phase)));
    }
    record Reading(double forward,double reflected){double swr(){return forward<=0?Double.NaN:TunerMatch.swr(Math.sqrt(reflected/forward));}}
    static Reading power(double watts,double gamma){return new Reading(watts,watts*Math.clamp(gamma,0,1)*Math.clamp(gamma,0,1));}
    static double displayed(double g,double matchedAt){return swr(matchedAt>=0?Math.min(.999,Math.abs(g-matchedAt)+.021):g);}
    static boolean matched(long tx,long saved,double swr){return saved>0&&Math.abs(tx-saved)<=Math.max(500,saved/500)&&swr<=LIMIT;}
    public static double needle(double value,double target){return value+.18*(target-value);}
}
