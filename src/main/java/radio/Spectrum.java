package radio;

import java.util.List;
import radio.RadioCatalog.Mode;

/** Pure game RF visualization; no microphone samples or real RF data. */
public final class Spectrum {
    private Spectrum(){}
    public record Signal(long hz,Mode mode,int width,double dbm){}
    public static double bin(double hz,double floor,List<Signal> peaks){
        double total=Math.pow(10,floor/10);
        for(Signal x:peaks){
            double offset=hz-x.hz, t=offset/Math.max(500,x.width), shape;
            shape=switch(x.mode){
                case USB->side(t);case LSB->side(-t);
                case AM->.7*Math.exp(-180*t*t)+.32*Math.exp(-72*Math.pow(Math.abs(t)-.3,2));
                case FM,NFM->.55*Math.exp(-11*t*t)+.24*Math.exp(-96*Math.pow(Math.abs(t)-.33,2));
                case CW,FT8->Math.exp(-12*t*t);
                default->Math.exp(-Math.pow(2.35*t,6));
            };
            total+=shape*Math.pow(10,Math.clamp(x.dbm,-180,-33)/10);
        }
        return 10*Math.log10(total);
    }
    private static double side(double t){return t<0?.00008*Math.exp(-20*t*t):Math.exp(-Math.pow(2.7*(t-.53),6));}
}
