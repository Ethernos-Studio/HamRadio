package radio;

import java.util.Locale;

/** Meter calibration and detector, independent of the screen and audio output level. */
public final class Instrument {
    public static double reference(long hz){return hz<=30_000_000?-73:-93;}
    public static double sPosition(double dbm,long hz){
        if(!Double.isFinite(dbm))return 0;
        double over=dbm-reference(hz);
        return over<=0?.60*Math.clamp(1+over/54,0,1):.60+.40*Math.clamp(over/60,0,1);
    }
    public static String sText(double dbm,long hz){
        if(!Double.isFinite(dbm))return "—";
        int over=(int)Math.round(dbm-reference(hz));
        return over>0?"S9 +"+over+" dB":"S"+Math.clamp((int)Math.round(9+(dbm-reference(hz))/6),0,9);
    }
    public static double swrPosition(double ratio){
        if(Double.isNaN(ratio)||ratio<1)return 0;
        return Math.min(1,(ratio-1)/(ratio+1)*1.5);
    }
    public static String swrText(double ratio){return ratio<1||Double.isNaN(ratio)?"—":ratio>=99?"≥99:1":String.format(Locale.ROOT,"%.2f:1",ratio);}
    public static double approach(double previous,double target,double seconds){
        double tau=target>previous?.025:.52;
        return previous+(target-previous)*-Math.expm1(-Math.clamp(seconds,0,.10)/tau);
    }
    public static double foldback(double swr){
        if(!Double.isFinite(swr))return .16;
        if(swr<=1.6)return 1;
        double g=(swr-1)/(swr+1),start=(1.6-1)/(1.6+1);
        return Math.max(.16,1/(1+8*(g*g-start*start)));
    }
    private Instrument(){}
}
