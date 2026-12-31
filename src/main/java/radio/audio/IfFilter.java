package radio.audio;

/** Cascaded Butterworth high/low sections on both complex branches. */
public final class IfFilter {
    // Two cascaded 2nd-order Butterworth sections per edge (4th-order / 24 dB per octave skirt), closer to a real crystal IF filter.
    private final Biquad hiI=new Biquad(),hi2I=new Biquad(),loI=new Biquad(),lo2I=new Biquad();
    private final Biquad hiQ=new Biquad(),hi2Q=new Biquad(),loQ=new Biquad(),lo2Q=new Biquad();
    private double low=-1,high=-1;
    private boolean steep;
    public void band(double low,double high){
        if(this.low==low&&this.high==high)return;this.low=low;this.high=high;steep=(high-low)<800;
        hiI.configure(low,true);hi2I.configure(low,true);loI.configure(high,false);lo2I.configure(high,false);
        hiQ.configure(low,true);hi2Q.configure(low,true);loQ.configure(high,false);lo2Q.configure(high,false);
    }
    public double real(double i,double q){
        if(steep)return lo2I.next(loI.next(hiI.next(hi2I.next(i))));
        return loI.next(hiI.next(i));
    }
    private static final class Biquad {
        double a1,a2,b0,b1,b2,z1,z2;
        void configure(double hz,boolean high){
            double w=Math.TAU*hz/ComplexMixer.RATE,c=Math.cos(w),a=Math.sin(w)/Math.sqrt(2), norm=1/(1+a);
            b0=(high?1+c:1-c)*.5*norm;b1=(high?-2:2)*b0;b2=b0;a1=-2*c*norm;a2=(1-a)*norm;
        }
        double next(double x){double y=b0*x+z1;z1=b1*x-a1*y+z2;z2=b2*x-a2*y;return y;}
    }
}
