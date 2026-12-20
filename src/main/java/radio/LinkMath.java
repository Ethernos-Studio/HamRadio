package radio;

/** Common receiver budget arithmetic, shared by game routing and the standalone link check. */
final class LinkMath {
    static double freeSpace(double mhz,double metres){return 32.4478+20*Math.log10(mhz)+20*Math.log10(Math.max(1,metres)/1000);}
    static double horizonLoss(double metres,double a,double b){
        double r=6_371_000,horizon=Math.sqrt(2*r*Math.max(1,a))+Math.sqrt(2*r*Math.max(1,b));
        return Math.min(90,30*Math.log10(1+Math.max(0,metres-horizon)/6000));
    }
    static double received(double watts,double txLine,double rxLine,double txGain,double rxGain,double path,double other){
        return 30+10*Math.log10(watts)-txLine-rxLine+txGain+rxGain-path-other;
    }
    static double dipole(double axisCos){
        double c=Math.min(1,Math.abs(axisCos));if(c>.9999)return -28;
        return 2.15+Math.max(-30,20*Math.log10(Math.cos(Math.PI*c/2)/Math.sqrt(1-c*c)));
    }
    static double rubber(double verticalCos){return -4+10*Math.log10(Math.max(.05,1-verticalCos*verticalCos));}
    // Representative LMR-240 published 100-ft attenuation points, converted to 100 m.
    private static final double[] MHZ={30,50,150,220,450,900,1500,1800,2500};
    private static final double[] DB100FT={1.2,1.5,2.6,3.2,4.5,6.6,8.6,9.4,11.3};
    public static double coax(double mhz,long meters) {
        double db=DB100FT[0]*Math.sqrt(mhz/MHZ[0]);
        for (int i=1;i<MHZ.length&&mhz>MHZ[0];i++) {
            double f=Math.min(1,Math.log(mhz/MHZ[i-1])/Math.log(MHZ[i]/MHZ[i-1]));
            db=DB100FT[i-1]+(DB100FT[i]-DB100FT[i-1])*f;
            if(f<1) break;
        }
        if(mhz>MHZ[MHZ.length-1])db*=Math.sqrt(mhz/MHZ[MHZ.length-1]); // extrapolated in game above the table
        return db*meters/30.48;
    }
    static double directPath(double mhz,double metres,double horizontal,double txHeight,double rxHeight,double obstacles,double rain){
        double diffraction=horizonLoss(horizontal,txHeight,rxHeight);
        if(mhz<=30&&diffraction>0){
            // Two effective terminal edges for the game's long-range HF path. J(v) per P.526 eq. 31.
            // Cap by the previous horizon loss so there is no near-horizon discontinuity.
            double midpoint=Math.max(0,horizontal*horizontal/(8*6_371_000)-(txHeight+rxHeight)/2);
            double v=midpoint*Math.sqrt(8/(299.792458/mhz*horizontal));
            double j=6.9+20*Math.log10(Math.hypot(1,v-.1)+v-.1);
            diffraction=Math.min(diffraction,2*j);
        }
        return freeSpace(mhz,metres)+diffraction+obstacles+rain;
    }
    static double hopDistance(double height,double elevation){
        double r=6_371_000,s=Math.sin(elevation),c=Math.cos(elevation);
        double t=Math.sqrt(r*r*s*s+2*r*height+height*height)-r*s;
        return 2*r*Math.atan2(t*c,r+t*s);
    }
    private LinkMath(){}
}
